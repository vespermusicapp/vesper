package `in`.nishantapps.vesper.playback.video

/**
 * Playback-session intent, deliberately independent of screen routes and player surfaces.
 * A failed candidate is tried at most once per song until Video mode is explicitly toggled.
 * Backgrounding releases the video decoder but retains intent and an explicit restore request.
 */
internal data class VideoModePreference(
    val enabled: Boolean = false,
    val trackId: String? = null,
    val attempted: Boolean = false,
    val restore: Boolean = false
) {
    fun select(id: String) = VideoModePreference(enabled=true,trackId=id)
    fun disable() = VideoModePreference()
    fun observe(id: String?) = if (trackId==id) this else copy(trackId=id,attempted=false,restore=false)
    fun markAttempt(id: String) = observe(id).copy(attempted=true,restore=false)
    fun nextPlayback() = copy(trackId=null,attempted=false,restore=false)
    fun suspendForBackground(id: String?) =
        if(enabled && id!=null) observe(id).copy(attempted=false,restore=true) else this

    /** Local recordings are only looked up after an explicit selection, including its restoration. */
    fun shouldOpen(id: String, remote: Boolean, visible: Boolean, audioReady: Boolean, playing: Boolean): Boolean =
        enabled && visible && audioReady && id==trackId && !attempted && (restore || (remote && playing))
}

/** Handoff preserves a pause made while verification was in progress or the app was backgrounded. */
internal data class VideoPlaybackHandoff(val positionMs: Long, val playWhenReady: Boolean)
