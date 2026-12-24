package `in`.nishantapps.vesper.playback.video

internal const val VIDEO_REVEAL_MS=360
internal const val VIDEO_RETIRE_MS=480L
internal const val VIDEO_FIRST_FRAME_WAIT_MS=1_500L

/** Warming a surface is not permission to reveal it. The frame must belong to
 * the active track and playback must have completed its audio handoff. */
internal fun videoRevealTarget(open:Boolean,rendered:Boolean,sameVisual:Boolean)=
    open && rendered && sameVisual
