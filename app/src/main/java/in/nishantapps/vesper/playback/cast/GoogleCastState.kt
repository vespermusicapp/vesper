package `in`.nishantapps.vesper.playback.cast

internal data class CastDeviceOption(val id: String, val name: String)

internal data class GoogleCastState(
    val available: Boolean = false,
    val initializing: Boolean = false,
    val devices: List<CastDeviceOption> = emptyList(),
    val connected: String? = null,
    val eligible: Boolean = false,
    val youtubeVideoId: String? = null,
    val loading: Boolean = false,
    val casting: Boolean = false,
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val message: String? = null
)
