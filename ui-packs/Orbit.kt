package vesper.plugin

import vesper.pack.*

class Entry : ReactivePack {
    override val minimumSdk = 2
    override fun layout(state: PackState): Layout {
        val base = layout(state.playing, state.hasTrack)
        return when {
            state.buffering -> base.copy(accent = 0xFFFFCC70.toInt())
            (state.activeDownloads ?: 0) > 0 -> base.copy(accent = 0xFF82CAFF.toInt())
            else -> base
        }
    }
    override fun layout(playing: Boolean, hasTrack: Boolean) = Layout(
        0xFF10121D.toInt(), 0xFFF3F3FF.toInt(),
        if (playing) 0xFF82F4CF.toInt() else 0xFFC3B6FF.toInt(),
        32, true, listOf("vinyl", "title", "artist", "timeline", "transport", "actions"),
        tabs = listOf("Home", "Search", "Player", "Lyrics", "Library"),
        home = listOf("Recent", "Mixes", "Discover"),
        library = listOf("Liked", "Playlists", "Downloads", "Device"),
        columns = 2, cornerDp = 22, transitionMs = 360, rotationMs = 18000,
        player = screen {
            gradient(if (playing) 0xFF143737.toInt() else 0xFF30294D.toInt(), 0xFF10121D.toInt()) {
                box(14) {
                    split {
                        artwork(228, Gesture.BOTH)
                        glass(26, 14) {
                            column(6) {
                                title()
                                artist()
                                timeline()
                                row {
                                    previous(18,5, 8,12, 18,19, 18,5, 8,12, 6,12, 6,5, 6,19)
                                    play(if (playing) 60 else 64)
                                    next(6,5, 16,12, 6,19, 6,5, 16,12, 18,12, 18,5, 18,19)
                                }
                                actions()
                            }
                        }
                    }
                }
            }
        },
        pages = screen {
            gradient(0xFF24213B.toInt(), 0xFF10121D.toInt()) { content() }
        }
    )
}
