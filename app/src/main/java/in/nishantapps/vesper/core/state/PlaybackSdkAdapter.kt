package `in`.nishantapps.vesper.core.state

import androidx.compose.runtime.snapshotFlow
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.Track
import vesper.core.PlaybackPort
import vesper.core.QueueView
import vesper.sdk.*
import java.util.UUID

/** Android boundary. No MediaController, Track or Record leaves this adapter. */
internal class PlaybackSdkAdapter(private val model: RoomModel) : PlaybackPort {
    private fun Track.summary(record: Record) = Song(title.take(256), (artist ?: record.artist).take(256))

    override val playback = snapshotFlow {
        val record = model.currentRecord
        val song = record?.tracks?.getOrNull(model.trackIndex)?.summary(record)
        Playback(song, model.playing, model.buffering, model.ready)
    }
    override val progress = snapshotFlow {
        Progress(model.position.coerceAtLeast(0), durationMs())
    }
    override val revisions = snapshotFlow { queue().revision }
    override fun ready() = model.ready
    override fun hasTrack() = model.currentRecord?.tracks?.getOrNull(model.trackIndex) != null
    override fun durationMs() = model.duration.coerceAtLeast(0L)
    override fun seekTo(positionMs: Long) = model.seekSdkPosition(positionMs)

    override fun transport(command: Transport) {
        when (command) {
            Transport.TOGGLE -> model.toggle()
            Transport.NEXT -> model.next()
            Transport.PREVIOUS -> model.previous()
            Transport.PREVIOUS_SONG -> model.previousSong()
            Transport.TOGGLE_SHUFFLE -> model.toggleShuffle()
            Transport.CYCLE_REPEAT -> model.toggleRepeat()
        }
    }

    // The model replaces its immutable list on every queue edit. Also invalidate on advance.
    private var lastTracks: List<Track>? = null
    private var lastIndex = -1
    private var token = UUID.randomUUID().toString()

    override fun queue(): QueueView {
        val record = model.currentRecord
        val tracks = record?.tracks.orEmpty()
        val index = model.trackIndex.takeIf { it in tracks.indices } ?: -1
        if (tracks !== lastTracks || index != lastIndex) {
            token = UUID.randomUUID().toString()
            lastTracks = tracks
            lastIndex = index
        }
        return object : QueueView {
            override val revision = token
            override val current = index
            override val total = tracks.size
            override fun song(index: Int) = tracks[index].summary(checkNotNull(record))
        }
    }

    override fun edit(command: QueueCommand): Boolean {
        if (!model.sdkQueueMatchesController()) return false
        val size = model.currentRecord?.tracks?.size ?: return false
        return when (command) {
            is QueueCommand.Play -> { model.playQueueIndex(command.index); true }
            is QueueCommand.Move -> model.moveQueueItem(command.from, command.to)
            is QueueCommand.Remove -> {
                model.removeQueueItem(command.index)
                model.currentRecord?.tracks?.size == size - 1
            }
            QueueCommand.ClearUpcoming -> {
                model.clearUpcomingQueue()
                model.currentRecord?.tracks?.lastIndex == model.trackIndex
            }
        }
    }
}
