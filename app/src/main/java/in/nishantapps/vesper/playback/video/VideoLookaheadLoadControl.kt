package `in`.nishantapps.vesper.playback.video

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

internal const val VIDEO_LOOKAHEAD_BUFFER_MS=5_000L
internal const val VIDEO_LOOKAHEAD_TTL_MS=60_000L
internal const val VIDEO_LOOKAHEAD_REFRESH_WINDOW_MS=45_000L
internal const val VIDEO_LOOKAHEAD_RETRY_MS=12_000L

/** A single early prebuffer helps manual skips. Renew only near the natural end. */
internal fun shouldBufferNextVideo(remainingMs:Long,attempted:Boolean,sinceAttemptMs:Long):Boolean =
    !attempted || (remainingMs in 0L..VIDEO_LOOKAHEAD_REFRESH_WINDOW_MS && sinceAttemptMs>=VIDEO_LOOKAHEAD_RETRY_MS)

/** Reject a stale or unready deck, and never promote one which needs an unrelated seek. */
internal fun canPromoteNextVideo(ageMs:Long,ready:Boolean,positionMs:Long,startMs:Long,endMs:Long):Boolean =
    ready && ageMs in 0L until VIDEO_LOOKAHEAD_TTL_MS &&
        positionMs>=startMs-250L && positionMs<=endMs-500L

/** Media3's normal active buffering policy, temporarily capped for the paused lookahead.
 * A network chunk already in flight may exceed the target slightly. */
@OptIn(UnstableApi::class)
internal class VideoLookaheadLoadControl(
    speculative:Boolean,
    private val delegate:DefaultLoadControl=DefaultLoadControl.Builder()
        .setBufferDurationsMs(5_000,20_000,500,1_500).build()
):LoadControl by delegate {
    @Volatile private var limited=speculative
    fun promote(){limited=false}
    override fun shouldContinueLoading(parameters:LoadControl.Parameters):Boolean =
        (!limited || parameters.bufferedDurationUs<VIDEO_LOOKAHEAD_BUFFER_MS*1_000L) &&
            delegate.shouldContinueLoading(parameters)
}
