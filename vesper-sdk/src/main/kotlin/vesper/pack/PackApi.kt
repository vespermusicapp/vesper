package vesper.pack

/** ABI 3. A pack supplies presentation only. All actions belong to the host. */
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
    val rotationMs: Int,
    val player: Node,
    val pages: Node
)

enum class Kind { COLUMN, ROW, SPLIT, BOX, GLASS, GRADIENT, ART, TITLE, ARTIST, TIMELINE, ACTIONS, PREV, PLAY, NEXT, CONTENT, MARK }
enum class Face { USER, SANS, SERIF, MONO }
enum class Gesture { NONE, SWIPE_TRACK, DOUBLE_LIKE, BOTH }

data class Node(val kind: Kind, val value: Int = 0, val extra: Int = 0,
    val points: List<Int> = emptyList(), val children: List<Node> = emptyList())

@DslMarker annotation class PackDsl

@PackDsl
class Components {
    private val nodes = mutableListOf<Node>()
    internal fun finish() = nodes.toList()
    private fun group(kind: Kind, value: Int, extra: Int = 0, body: Components.() -> Unit) {
        nodes.add(Node(kind, value, extra, children = Components().apply(body).finish()))
    }
    fun column(gap: Int = 8, body: Components.() -> Unit) = group(Kind.COLUMN, gap, body = body)
    fun row(gap: Int = 8, body: Components.() -> Unit) = group(Kind.ROW, gap, body = body)
    fun split(at: Int = 560, gap: Int = 16, body: Components.() -> Unit) = group(Kind.SPLIT, at, gap, body)
    fun box(padding: Int = 0, body: Components.() -> Unit) = group(Kind.BOX, padding, body = body)
    fun glass(radius: Int = 20, padding: Int = 12, body: Components.() -> Unit) =
        group(Kind.GLASS, radius, padding, body)
    fun gradient(top: Int, bottom: Int, body: Components.() -> Unit) = group(Kind.GRADIENT, top, bottom, body)
    fun artwork(size: Int = 206, gesture: Gesture = Gesture.NONE) { nodes += Node(Kind.ART, size, gesture.ordinal) }
    fun title(face: Face = Face.USER) { nodes += Node(Kind.TITLE, face.ordinal) }
    fun artist(face: Face = Face.USER) { nodes += Node(Kind.ARTIST, face.ordinal) }
    fun timeline() { nodes += Node(Kind.TIMELINE) }
    fun actions() { nodes += Node(Kind.ACTIONS) }
    fun previous(vararg path: Int) { nodes += Node(Kind.PREV, points = path.toList()) }
    fun play(size: Int = 58) { nodes += Node(Kind.PLAY, size) }
    fun next(vararg path: Int) { nodes += Node(Kind.NEXT, points = path.toList()) }
    fun content() { nodes += Node(Kind.CONTENT) }
    fun mark(vararg path: Int) { nodes += Node(Kind.MARK, points = path.toList()) }
}

fun screen(body: Components.() -> Unit): Node = Components().apply(body).finish().single()

/** ABI 4. The host sends only bounded status fields. A missing grant is represented by null. */
data class PackState(
    val playing: Boolean,
    val hasTrack: Boolean,
    val buffering: Boolean,
    val ready: Boolean,
    val activeDownloads: Int? = null
)

interface ReactivePack : PlayerPack {
    val minimumSdk: Int
    fun layout(state: PackState): Layout
    override fun layout(playing: Boolean, hasTrack: Boolean) =
        layout(PackState(playing, hasTrack, buffering = false, ready = false))
}
