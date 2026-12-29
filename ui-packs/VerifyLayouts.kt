package vesper.pack

fun main() {
    var rejects = 0
    fun reject(run: () -> Unit) {
        check(runCatching(run).exceptionOrNull() is IllegalArgumentException)
        rejects++
    }
    val orbit = orbit.Entry()
    val current = PackState(true, true, false, true)
    check(orbit.minimumSdk == 2)
    check(orbit.layout(current).accent != orbit.layout(current.copy(activeDownloads = 1)).accent)
    check(orbit.layout(current).accent != orbit.layout(current.copy(buffering = true)).accent)
    for (pack in listOf(orbit, paper.Entry(), starter.Entry())) {
        for (playing in listOf(false, true)) for (loaded in listOf(false, true)) {
            val layout = pack.layout(playing, loaded)
            for (node in listOf(layout.player, layout.pages)) {
                val player = node == layout.player
                val encoded = TreeCodec.encode(node)
                check(TreeCodec.decode(encoded, player) == node)
                for (length in encoded.indices) reject { TreeCodec.decode(encoded.copyOf(length), player) }
                reject { TreeCodec.decode(encoded + 0, player) }
                reject { TreeCodec.decode(encoded, !player) }
                reject { TreeCodec.decode(encoded.clone().apply { this[1] = -1 }, player) }
                reject { TreeCodec.decode(encoded.clone().apply { this[0]++ }, player) }
            }
        }
    }
    reject { TreeCodec.decode(IntArray(3000), false) }
    reject { TreeCodec.decode(TreeCodec.encode(screen { box(200) { content() } }), false) }
    reject { TreeCodec.decode(TreeCodec.encode(screen { column { play(); play() } }), true) }
    reject { TreeCodec.decode(TreeCodec.encode(screen { previous(1,2,3,25) }), true) }
    reject { TreeCodec.decode(TreeCodec.encode(screen { split { actions() } }), true) }
    var deep = Node(Kind.CONTENT)
    repeat(8) { deep = Node(Kind.BOX, children = listOf(deep)) }
    reject { TreeCodec.encode(deep) }
    println("Validated three packs across 12 state combinations and $rejects rejected inputs")
}
