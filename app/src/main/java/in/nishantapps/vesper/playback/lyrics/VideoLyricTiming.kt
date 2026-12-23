package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import `in`.nishantapps.vesper.playback.video.AudioVideoAlignment
import `in`.nishantapps.vesper.playback.video.FingerprintAnchor
import `in`.nishantapps.vesper.playback.video.hasFingerprintDiscontinuity
import kotlin.math.roundToLong

/** A continuous, verified portion of the song/video mapping. Coordinates are milliseconds. */
internal data class VideoLyricSpan(val audioStart:Long,val audioEnd:Long,val videoStart:Long,val videoEnd:Long) {
    fun time(at:Long):Long=videoStart+((at-audioStart).toDouble()*(videoEnd-videoStart)/(audioEnd-audioStart)).roundToLong()
    fun audioAt(at:Long):Long=audioStart+((at-videoStart).toDouble()*(audioEnd-audioStart)/(videoEnd-videoStart)).roundToLong()
}
private class TimingRun(val spans:List<VideoLyricSpan>) {
    val start=spans.first().audioStart
    val end=spans.last().audioEnd
    fun time(at:Long)=spans.firstOrNull{at<=it.audioEnd}?.time(at) ?: spans.last().videoEnd
}

/**
 * Interpolate small drift between matching fingerprints. A large change of offset is an edit,
 * not a speed change: retain the 8-second matched neighborhoods and leave the uncertain interval
 * unhighlighted until additional landmarks narrow it. Extrapolate the outer offsets, clipped to
 * the actual video length (including an added intro or a trimmed song).
 */
internal fun AudioVideoAlignment.lyricSpans(audioDuration:Long,videoDuration:Long):List<VideoLyricSpan> {
    if(audioDuration<=0 || videoDuration<=0)return emptyList()
    val points=anchors.filter{it.audioMs in 0..audioDuration && it.videoMs in 0..videoDuration}
    if(points.isEmpty())return emptyList()
    val raw=mutableListOf<VideoLyricSpan>()
    fun add(a:Long,b:Long,c:Long,d:Long) {
        if(b<=a || d<=c || d<=0 || c>=videoDuration)return
        val full=VideoLyricSpan(a,b,c,d)
        val start=maxOf(a,0,if(c<0)full.audioAt(0) else a)
        val end=minOf(b,audioDuration,if(d>videoDuration)full.audioAt(videoDuration) else b)
        if(end<=start)return
        val v0=full.time(start).coerceIn(0L,videoDuration)
        val v1=full.time(end).coerceIn(0L,videoDuration)
        if(v1>v0)raw.add(VideoLyricSpan(start,end,v0,v1))
    }
    val first=points.first()
    val last=points.last()
    add(0,first.audioMs,first.videoMs-first.audioMs,first.videoMs)
    for((a,b) in points.zipWithNext()) {
        if(!hasFingerprintDiscontinuity(a,b)) {
            add(a.audioMs,b.audioMs,a.videoMs,b.videoMs)
            continue
        }
        val midpoint=a.audioMs+(b.audioMs-a.audioMs)/2
        val leftOffset=a.videoMs-a.audioMs
        val rightOffset=b.videoMs-b.audioMs
        var left=minOf(a.audioMs+4_000L,midpoint)
        var right=maxOf(b.audioMs-4_000L,midpoint)
        // A shortened video can put the two known neighborhoods on top of each other.
        // Remove the unverified audio interval instead of producing backwards timestamps.
        if(left+leftOffset>right+rightOffset) {
            val cut=(left+leftOffset+right+rightOffset)/2
            left=minOf(left,cut-leftOffset)
            right=maxOf(right,cut-rightOffset)
        }
        add(a.audioMs,left,a.videoMs,left+leftOffset)
        add(right,b.audioMs,right+rightOffset,b.videoMs)
    }
    add(last.audioMs,audioDuration,last.videoMs,audioDuration+last.videoMs-last.audioMs)
    return raw
}

private fun List<VideoLyricSpan>.runs():List<TimingRun> {
    val groups=mutableListOf<MutableList<VideoLyricSpan>>()
    for(span in this) {
        val previous=groups.lastOrNull()?.lastOrNull()
        if(previous!=null && previous.audioEnd==span.audioStart && previous.videoEnd==span.videoStart)
            groups.last().add(span)
        else groups.add(mutableListOf(span))
    }
    return groups.map(::TimingRun)
}
private fun TimingRun.mapCue(cue:YouTubeTranscriptCue):YouTubeTranscriptCue? {
    val a=maxOf(cue.startOffsetMs,start)
    val b=minOf(cue.startOffsetMs+cue.durationMs.coerceAtLeast(0),end)
    if(b<a || b==a && cue.durationMs>0)return null
    if(a !in start..end)return null
    val va=time(a);val vb=time(b)
    if(vb<va || vb==va && cue.durationMs>0)return null
    return cue.copy(startOffsetMs=va,durationMs=vb-va)
}

private fun TimingRun.mapLine(line:WordLyricLine):WordLyricLine? {
    var cue=mapCue(line.cue) ?: return null
    val words=line.words.mapNotNull { word->
        // Do not light an unmatched word e.g. across a dialogue-only inserted scene.
        if(word.startMs<start || word.endMs>end || word.endMs<word.startMs)return@mapNotNull null
        val a=time(word.startMs)
        val b=time(word.endMs)
        if(b<a)return@mapNotNull null
        word.copy(startMs=a,endMs=b)
    }
    if(line.words.isNotEmpty() && words.isEmpty())return null
    val clipped=words.size!=line.words.size && words.isNotEmpty()
    val from=if(clipped)words.minOf{it.from}.coerceIn(0,cue.text.length) else 0
    val to=if(clipped)words.maxOf{it.to}.coerceIn(from,cue.text.length) else cue.text.length
    if(to<=from)return null
    if(clipped) {
        // An edit can split a line. Keep the original text offsets meaningful in each fragment.
        val startMs=maxOf(cue.startOffsetMs,words.minOf{it.startMs})
        val endMs=minOf(cue.startOffsetMs+cue.durationMs,words.maxOf{it.endMs})
        if(endMs<=startMs)return null
        cue=cue.copy(startOffsetMs=startMs,durationMs=endMs-startMs,text=cue.text.substring(from,to))
    }
    val timedWords=if(clipped)words.map{it.copy(from=it.from-from,to=it.to-from)} else words
    return line.copy(cue=cue,words=timedWords,background=line.background.mapNotNull{mapLine(it)})
}

internal data class VideoTimedLyrics(val rich:RichLyrics?,val cues:List<YouTubeTranscriptCue>)

/**
 * Materialize a separate video-timed lyric document. Every cue boundary, timed word/syllable,
 * backing vocal and text range is copied and retimed; the provider original is never mutated.
 */
internal fun retimeVideoLyrics(rich:RichLyrics?,cues:List<YouTubeTranscriptCue>,alignment:AudioVideoAlignment,
    audioDurationMs:Long,videoDurationMs:Long):VideoTimedLyrics {
    val runs=alignment.lyricSpans(audioDurationMs,videoDurationMs).runs()
    if(rich!=null) {
        val lines=rich.lines.flatMap{line->runs.mapNotNull{it.mapLine(line)}}
            .sortedBy{it.cue.startOffsetMs}.distinctBy{it.cue.startOffsetMs to it.cue.text}
        return VideoTimedLyrics(rich.copy(lines=lines),lines.map{it.cue})
    }
    val mapped=cues.flatMap{cue->runs.mapNotNull{it.mapCue(cue)}}.sortedBy{it.startOffsetMs}
        .distinctBy{it.startOffsetMs to it.text}
    return VideoTimedLyrics(null,mapped)
}
