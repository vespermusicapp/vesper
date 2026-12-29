package vesper.plugin

import vesper.pack.*

class Entry : PlayerPack {
    override fun layout(playing: Boolean, hasTrack: Boolean) = Layout(
        0xFFFFF5E7.toInt(), 0xFF291D19.toInt(), 0xFFAC381E.toInt(),
        if (hasTrack) 42 else 36, false,
        listOf("artist", "title", "bars", "transport", "timeline")
    )
}
