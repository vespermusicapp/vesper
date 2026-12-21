package vesper.sdk

data class VesperHomeItem(
    val id: String,
    val title: String,
    val artist: String,
    val open: () -> Unit
)

data class VesperHomeShelf(
    val id: String,
    val title: String,
    val subtitle: String,
    val items: List<VesperHomeItem>
)

data class VesperHomeData(
    val shelves: List<VesperHomeShelf>,
    val loading: Boolean,
    val error: String
)

data class VesperPlayback(
    val hasTrack: Boolean,
    val title: String,
    val artist: String,
    val playing: Boolean,
    val positionMs: Double,
    val durationMs: Double,
    val progress: Double,
    val toggle: () -> Unit,
    val previous: () -> Unit,
    val next: () -> Unit,
    val seek: (Double) -> Unit
)

data class VesperData(val home: VesperHomeData, val playback: VesperPlayback)
