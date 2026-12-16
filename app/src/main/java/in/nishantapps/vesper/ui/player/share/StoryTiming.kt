package `in`.nishantapps.vesper.ui.player.share

import kotlin.math.min

/** LRC provides starts, not ends. Bound the final and unusually sparse lines. */
internal fun activeStoryCue(cues:List<ClipCue>,position:Long):Int {
    val index=cues.indexOfLast { it.ms<=position }
    if(index<0)return -1
    val end=min(cues.getOrNull(index+1)?.ms ?: Long.MAX_VALUE,cues[index].ms+12_000)
    return if(position<end)index else -1
}

internal fun storyLyricOpacity(elapsed:Long,duration:Long,position:Long,start:Long,next:Long?,mode:ClipMode):Float {
    if(mode==ClipMode.PLAYER || position<start)return 0f
    val end=min(next ?: Long.MAX_VALUE,start+12_000)
    if(position>=end)return 0f
    val line=min((position-start)/220f,(end-position)/220f).coerceIn(0f,1f)
    // Hybrid keeps the cover and lyrics together, without hiding lyrics at
    // the beginning or end of the clip. Use the same cue fades in both modes.
    return line
}

/** Smoothstep: deterministic motion, independent of render frame rate. */
internal fun storyLineMotion(position:Long,start:Long):Float {
    val t=((position-start)/320f).coerceIn(0f,1f)
    return t*t*(3f-2f*t)
}


internal fun clipCues(result:`in`.nishantapps.vesper.playback.lyrics.LyricLines):List<ClipCue> {
    val rich=result.rich?.lines.orEmpty().associateBy{it.cue}
    return result.cues.map { cue ->
        ClipCue(cue.startOffsetMs,cue.text,rich[cue]?.words.orEmpty().filter {
            it.from>=0 && it.to>it.from && it.to<=cue.text.length && it.startMs>=0 && it.endMs>=it.startMs
        })
    }.sortedBy{it.ms}
}
