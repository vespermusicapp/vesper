package vesper.plugin

import vesper.pack.*

class Entry : PlayerPack {
    override fun layout(playing: Boolean, hasTrack: Boolean) = Layout(
        0xFFFFF5E7.toInt(), 0xFF291D19.toInt(), 0xFFAC381E.toInt(),
        if (hasTrack) 42 else 36, false,
        listOf("artist", "title", "artwork", "transport", "timeline", "actions"),
        tabs = listOf("Home", "Library", "Search", "Player", "Lyrics"),
        home = listOf("Mixes", "Recent", "Discover"),
        library = listOf("Playlists", "Downloads", "Liked", "Device"),
        columns = 1, cornerDp = 4, transitionMs = 180, rotationMs = 0,
        player = screen {
            box(18) {
                column(8) {
                    artist(Face.MONO)
                    title(Face.SERIF)
                    split(at = 480, gap = 10) {
                        artwork(198, Gesture.SWIPE_TRACK)
                        column(4) {
                            row {
                                previous(16,4, 8,12, 16,20)
                                play(54)
                                next(8,4, 16,12, 8,20)
                            }
                            timeline()
                            actions()
                        }
                    }
                }
            }
        },
        pages = screen { box(4) { content() } }
    )
}
