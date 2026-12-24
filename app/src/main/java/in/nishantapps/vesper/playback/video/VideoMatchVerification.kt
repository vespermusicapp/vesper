package `in`.nishantapps.vesper.playback.video

import kotlin.math.abs

/** Independent, monotone audio evidence is required before handing off or saving a candidate.
 * Short overlapping landmarks from a single chorus are not independent evidence. */
internal fun verifiedVideoAlignment(points: List<FingerprintAnchor>, audioDurationMs: Long,
    videoDurationMs: Long): AudioVideoAlignment? {
    if (audioDurationMs < 10_000L || videoDurationMs < 10_000L) return null
    val confident = points.filter {
        it.confidence.isFinite() && it.confidence in .86..1.01 &&
            it.audioMs in 0..audioDurationMs && it.videoMs in 0..videoDurationMs
    }.sortedWith(compareBy<FingerprintAnchor> { it.audioMs }.thenByDescending { it.confidence })
    if (confident.size < 2) return null
    val separation = minOf(12_000L, audioDurationMs-6_000L, videoDurationMs-6_000L)
    val maxOffsetChange = (abs(videoDurationMs-audioDurationMs)+15_000L).coerceIn(15_000L,90_000L)
    var best: Pair<FingerprintAnchor,FingerprintAnchor>? = null
    for (i in confident.indices) for (j in i+1 until confident.size) {
        val a=confident[i]; val b=confident[j]
        if (b.audioMs-a.audioMs < separation || b.videoMs-a.videoMs < separation) continue
        if (abs((b.videoMs-b.audioMs)-(a.videoMs-a.audioMs)) > maxOffsetChange) continue
        if (best == null || a.confidence+b.confidence > best.first.confidence+best.second.confidence)
            best=a to b
    }
    val pair=best ?: return null
    // Start with only the two verified independent landmarks; later refinement fills in edits.
    return AudioVideoAlignment(listOf(pair.first,pair.second))
}

/** Pick a second window well away from the first; prefer a section on the other side of the song. */
internal fun verificationWindowStart(durationMs: Long, firstCenterMs: Long, lengthMs: Long): Long {
    val last=(durationMs-lengthMs).coerceAtLeast(0L)
    val fraction=if(firstCenterMs < durationMs/2) .78 else .20
    val preferred=(durationMs*fraction-lengthMs/2).toLong().coerceIn(0L,last)
    val farthest=if(firstCenterMs < durationMs/2) last else 0L
    val chosen=if(abs(preferred+lengthMs/2-firstCenterMs)>=12_000L) preferred else farthest
    return (chosen/100)*100
}
