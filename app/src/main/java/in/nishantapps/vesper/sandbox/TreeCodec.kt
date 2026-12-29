package vesper.pack

/** Only primitive arrays cross Binder. No plugin classes are deserialized in the UI process. */
internal object TreeCodec {
    private const val VERSION = 3
    private const val MAX_DEPTH = 8
    private const val MAX_NODES = 48
    private const val MAX_POINTS = 40
    private const val LIMIT = MAX_NODES * (5 + MAX_POINTS) + 1
    private val playerSlots = setOf(Kind.ART, Kind.TITLE, Kind.ARTIST, Kind.TIMELINE,
        Kind.ACTIONS, Kind.PREV, Kind.PLAY, Kind.NEXT)

    fun encode(root: Node): IntArray {
        val data = mutableListOf(VERSION)
        var count = 0
        fun write(n: Node, depth: Int) {
            require(depth <= MAX_DEPTH && ++count <= MAX_NODES)
            require(n.children.size <= 10 && n.points.size <= MAX_POINTS)
            data.add(n.kind.ordinal)
            data.add(n.value)
            data.add(n.extra)
            data.add(n.points.size)
            data.addAll(n.points)
            data.add(n.children.size)
            n.children.forEach { write(it, depth + 1) }
        }
        write(root, 1)
        return data.toIntArray()
    }

    fun decode(data: IntArray?, player: Boolean): Node {
        require(data != null && data.size in 6..LIMIT && data[0] == VERSION)
        var index = 1
        var count = 0
        val seen = mutableSetOf<Kind>()
        fun take(): Int {
            require(index < data.size)
            return data[index++]
        }
        fun read(depth: Int): Node {
            require(depth <= MAX_DEPTH && ++count <= MAX_NODES)
            val kind = requireNotNull(Kind.entries.getOrNull(take()))
            val value = take()
            val extra = take()
            val length = take()
            require(length == 0 || (kind in setOf(Kind.MARK, Kind.PREV, Kind.NEXT) &&
                length in 4..MAX_POINTS && length % 2 == 0))
            val path = List(length) { take().also { require(it in 0..24) } }
            val children = take()
            when (kind) {
                Kind.COLUMN, Kind.ROW -> require(player && value in 0..32 && children in 1..8)
                Kind.SPLIT -> require(player && value in 360..1000 && extra in 0..32 && children == 2)
                Kind.BOX -> require(value in 0..32 && children == 1)
                Kind.GLASS -> require(value in 0..48 && extra in 0..24 && children == 1)
                Kind.GRADIENT -> require(children == 1)
                else -> {
                    require(children == 0)
                    if (kind != Kind.MARK) require(seen.add(kind))
                    when (kind) {
                        Kind.TITLE, Kind.ARTIST -> require(value in Face.entries.indices)
                        Kind.ART -> require(value in 88..360 && extra in Gesture.entries.indices)
                        Kind.PLAY -> require(value in 48..96)
                        Kind.MARK -> require(player && path.isNotEmpty())
                        else -> Unit
                    }
                }
            }
            return Node(kind, value, extra, path, List(children) { read(depth + 1) })
        }
        val root = read(1)
        require(index == data.size && seen == (if (player) playerSlots else setOf(Kind.CONTENT)))
        return root
    }
}
