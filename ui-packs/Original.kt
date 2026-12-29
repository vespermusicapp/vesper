package vesper.plugin

import vesper.pack.*

/** Vesper's warm, glass-style player, expressed using the standalone pack ABI. */
class Entry : PlayerPack {
    override fun layout(playing: Boolean, hasTrack: Boolean) = Layout(
        0xFF100D0B.toInt(), 0xFFFFF9F4.toInt(), 0xFFF5C3AE.toInt(),
        34, false, listOf("artwork", "title", "artist", "timeline", "transport", "actions"),
        tabs = listOf("Home", "Search", "Player", "Lyrics", "Library"),
        home = listOf("Recent", "Discover", "Mixes"),
        library = listOf("Playlists", "Liked", "Downloads", "Device"),
        columns = 2, cornerDp = 28, transitionMs = 300, rotationMs = 0,
        player = screen {
            gradient(0xFF53443C.toInt(), 0xFF100D0B.toInt()) {
                box(16) {
                    split(at = 540, gap = 18) {
                        artwork(282, Gesture.BOTH)
                        column(6) {
                            title()
                            artist()
                            timeline()
                            glass(32, 6) {
                                row {
                                    previous(7,5, 7,19, 7,12, 18,5, 18,19, 7,12)
                                    play(56)
                                    next(17,5, 17,19, 17,12, 6,5, 6,19, 17,12)
                                }
                            }
                            actions()
                        }
                    }
                }
            }
        },
        pages = screen { gradient(0xFF30251F.toInt(), 0xFF100D0B.toInt()) { content() } }
    )
}
