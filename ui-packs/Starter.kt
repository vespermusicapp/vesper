package vesper.plugin

import vesper.pack.*

/** Copy this file and keep the package and class name for the worker entry point. */
class Entry : ReactivePack {
    override val minimumSdk = 2

    override fun layout(state: PackState) = Layout(
        background = 0xFF171426.toInt(),
        foreground = 0xFFFCFAFF.toInt(),
        accent = if (state.buffering) 0xFFFFCE84.toInt() else 0xFFB2A2FF.toInt(),
        titleSp = if (state.hasTrack) 32 else 26,
        centered = true,
        rows = listOf("artwork", "title", "artist", "timeline", "transport", "actions"),
        tabs = listOf("Home", "Search", "Player", "Lyrics", "Library"),
        home = listOf("Recent", "Mixes", "Discover"),
        library = listOf("Liked", "Playlists", "Downloads", "Device"),
        columns = 2, cornerDp = 20, transitionMs = 240, rotationMs = 0,
        player = screen {
            column(12) {
                artwork(220)
                title()
                artist()
                timeline()
                row { previous(); play(60); next() }
                actions()
            }
        },
        pages = screen { box(8) { content() } }
    )
}
