package vesper.pack

/** ABI 2. A pack supplies presentation only. All actions belong to the host. */
interface PlayerPack {
    fun layout(playing: Boolean, hasTrack: Boolean): Layout
}

data class Layout(
    val background: Int,
    val foreground: Int,
    val accent: Int,
    val titleSp: Int,
    val centered: Boolean,
    val rows: List<String>,
    val tabs: List<String>,
    val home: List<String>,
    val library: List<String>,
    val columns: Int,
    val cornerDp: Int,
    val transitionMs: Int,
    val rotationMs: Int
)
