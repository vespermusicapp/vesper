package vesper.plugin

import vesper.pack.*

class Entry : PlayerPack {
    override fun layout(playing: Boolean, hasTrack: Boolean) = Layout(
        0xFF10121D.toInt(), 0xFFF3F3FF.toInt(),
        if (playing) 0xFF82F4CF.toInt() else 0xFFC3B6FF.toInt(),
        32, true, listOf("vinyl", "title", "artist", "timeline", "transport", "actions"),
        tabs = listOf("Home", "Search", "Player", "Lyrics", "Library"),
        home = listOf("Recent", "Mixes", "Discover"),
        library = listOf("Liked", "Playlists", "Downloads", "Device"),
        columns = 2, cornerDp = 22, transitionMs = 360, rotationMs = 18000
    )
}
