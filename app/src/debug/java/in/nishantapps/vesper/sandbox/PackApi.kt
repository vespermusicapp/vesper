package vesper.pack

/** ABI 1. A pack supplies presentation only. All actions belong to the host. */
interface PlayerPack {
    fun layout(playing: Boolean, hasTrack: Boolean): Layout
}

data class Layout(
    val background: Int,
    val foreground: Int,
    val accent: Int,
    val titleSp: Int,
    val centered: Boolean,
    val rows: List<String>
)
