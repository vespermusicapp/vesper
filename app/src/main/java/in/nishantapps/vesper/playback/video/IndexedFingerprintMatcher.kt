package `in`.nishantapps.vesper.playback.video

import kotlin.math.abs
import kotlin.math.sqrt

internal const val FAST_MATCH_FRAMES=50 // 5 seconds of actual audio, decoded faster than realtime.

/** Spectral landmark index: vote for offsets using pairs of strong bands before full verification. */
private fun landmarks(frame:FloatArray?):IntArray {
    if(frame==null || frame.size<4)return intArrayOf()
    val peaks=frame.indices.sortedByDescending{frame[it]}.take(3)
    return intArrayOf(minOf(peaks[0],peaks[1])*32+maxOf(peaks[0],peaks[1]),
        minOf(peaks[0],peaks[2])*32+maxOf(peaks[0],peaks[2]),
        minOf(peaks[1],peaks[2])*32+maxOf(peaks[1],peaks[2]))
}
private fun similarity(a:FloatArray,b:FloatArray):Double {
    var sum=0.0
    for(i in a.indices)sum+=a[i]*b[i]
    return sum.coerceIn(-1.0,1.0)
}
private fun delta(a:FloatArray?,b:FloatArray?):FloatArray? {
    if(a==null || b==null)return null
    val result=FloatArray(a.size){a[it]-b[it]}
    var squared=0.0
    for(f in result)squared+=f*f
    val norm=sqrt(squared)
    return if(norm<1e-5)null else FloatArray(result.size){(result[it]/norm).toFloat()}
}

/** Conservative early match. An ambiguous or weak result is left to the longer baseline matcher. */
internal fun indexedFingerprintMatches(song:AudioFingerprint,video:AudioFingerprint):List<FingerprintAnchor> {
    if(song.frames.size<FAST_MATCH_FRAMES || video.frames.size<FAST_MATCH_FRAMES)return emptyList()
    val index=HashMap<Int,MutableList<Int>>()
    video.frames.forEachIndexed{at,frame->landmarks(frame).forEach{hash->index.getOrPut(hash){arrayListOf()}.add(at)}}
    val aDelta=song.frames.mapIndexed{i,f->delta(f,song.frames.getOrNull(i-1))}
    val bDelta=video.frames.mapIndexed{i,f->delta(f,video.frames.getOrNull(i-1))}
    val window=FAST_MATCH_FRAMES
    val starts=(0..song.frames.size-window step 20).toMutableList()
    if(starts.last()!=song.frames.size-window)starts.add(song.frames.size-window)
    val result=mutableListOf<FingerprintAnchor>()
    for(a in starts) {
        val count=video.frames.size-window+1
        val votes=IntArray(count)
        for(k in 0 until window step 2) {
            val visited=HashSet<Int>()
            for(hash in landmarks(song.frames[a+k]))for(at in index[hash].orEmpty()) {
                val b=at-k
                if(b in votes.indices && visited.add(b))votes[b]++
            }
        }
        // Exact landmark votes are only a shortlist; compare nearby offsets to tolerate codec/time jitter.
        val shortlist=votes.indices.sortedByDescending{votes[it]}.take(24)
            .filter{votes[it]>=4}.flatMap{b->(b-2..b+2).filter{it in votes.indices}}.distinct()
        val scores=shortlist.mapNotNull{b->
            var shape=0.0;var movement=0.0;var used=0;var changed=0
            for(k in 0 until window) {
                val x=song.frames[a+k] ?: continue
                val y=video.frames[b+k] ?: continue
                shape+=similarity(x,y);used++
                val dx=aDelta[a+k];val dy=bDelta[b+k]
                if(k>0 && dx!=null && dy!=null){movement+=similarity(dx,dy);changed++}
            }
            if(used<window*.86 || changed<window*.66)null else b to (.70*shape/used+.30*movement/changed)
        }.sortedByDescending{it.second}
        val best=scores.firstOrNull() ?: continue
        val alternative=scores.firstOrNull{abs(it.first-best.first)>8}?.second ?: -1.0
        // Short windows must beat both strict confidence and uniqueness thresholds.
        if(best.second<.89 || best.second-alternative<.065)continue
        val center=window/2*FINGERPRINT_FRAME_MS
        result.add(FingerprintAnchor(song.startMs+a*FINGERPRINT_FRAME_MS+center,
            video.startMs+best.first*FINGERPRINT_FRAME_MS+center,best.second))
    }
    val strongest=result.maxByOrNull{it.confidence} ?: return emptyList()
    val offset=strongest.videoMs-strongest.audioMs
    // First result describes one verified neighborhood, not the entire song. Longer probes refine edits.
    return result.filter{abs((it.videoMs-it.audioMs)-offset)<=200L}.sortedBy{it.audioMs}
}
