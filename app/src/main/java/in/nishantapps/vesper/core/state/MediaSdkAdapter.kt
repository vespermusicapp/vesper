package `in`.nishantapps.vesper.core.state

import androidx.compose.runtime.snapshotFlow
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.SongMenuTarget
import `in`.nishantapps.vesper.core.model.isNativePlaylist
import `in`.nishantapps.vesper.core.model.playsDirectlyOnTap
import kotlinx.coroutines.flow.map
import vesper.core.MediaPort
import vesper.sdk.*
import java.util.UUID

internal class MediaSdkAdapter(private val m: RoomModel) : MediaPort {
    private val selections = LinkedHashMap<String, Record>()
    private var revision = m.youtubeAccountRevision
    private fun invalidate() {
        if (revision != m.youtubeAccountRevision) {
            selections.clear()
            revision = m.youtubeAccountRevision
        }
    }
    private fun item(record: Record): MediaItem {
        invalidate()
        val key = selections.entries.firstOrNull { it.value.id == record.id }?.key ?: UUID.randomUUID().toString()
        selections.remove(key)
        selections[key] = record
        if (selections.size > 256) selections.remove(selections.keys.first())
        return MediaItem(key, record.title.take(256), record.artist.take(256), record.tracks.size)
    }
    override fun browse(shelf: Shelf, offset: Int, limit: Int) = snapshotFlow {
        val rows = when (shelf) {
            Shelf.DISCOVER -> m.remoteHome + m.remoteHomeSections.flatMap { it.records }
            Shelf.MIXES -> m.dailyMixRecords
            Shelf.LIKED -> m.records.filter { it.id in m.liked }
            Shelf.RECENT -> m.recentlyPlayedSongs
            Shelf.PLAYLISTS -> m.nativePlaylistRecords
            Shelf.DEVICE -> m.deviceRecords
            Shelf.DOWNLOADS -> m.downloadedRecords
        }
        m.youtubeAccountRevision to rows.asSequence().filterNot { it.isDemo }.distinctBy { it.id }
            .drop(offset).take(limit).toList()
    }.map { (version, rows) -> if (version == m.youtubeAccountRevision) rows.map(::item) else emptyList() }

    override suspend fun search(term: String, online: Boolean) =
        m.searchQueueSongs(term, online).filterNot { it.isDemo }.take(40).map(::item)

    override val downloads = snapshotFlow {
        Downloads(m.downloadActiveCount, m.downloadQueuedCount, m.downloadPausedCount, m.downloadFailedCount)
    }
    override val lyrics = snapshotFlow {
        val id = m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id
        val doc = id?.let { m.playerLyricDocument(it) }
        Lyrics(doc?.cues.orEmpty().take(300).map { LyricLine(it.startOffsetMs, it.text.take(512)) },
            doc?.plain.orEmpty().take(16384))
    }
    override val videoOpen = snapshotFlow { m.musicVideo.isOpen }
    override val account = snapshotFlow {
        when {
            m.youtubeAccountBusy -> AccountStatus.BUSY
            m.youtubeAccountConnected -> AccountStatus.CONNECTED
            else -> AccountStatus.DISCONNECTED
        }
    }
    override val settings = snapshotFlow { Preferences(m.downloadWifiOnly) }
    override fun execute(action: Action): Boolean {
        invalidate()
        when (action) {
            is Action.Play -> {
                val record = selections[action.token] ?: return false
                if (!m.ready || record.tracks.isEmpty()) return false
                m.play(record)
            }
            is Action.Like -> {
                val record = selections[action.token] ?: return false
                if ((record.id in m.liked) != action.liked) m.toggleLike(record)
            }
            is Action.CreatePlaylist -> return m.createPlaylist(action.title.trim()) != null
            is Action.AddToPlaylist -> {
                val playlist = selections[action.playlist]?.takeIf { it.isNativePlaylist } ?: return false
                val song = selections[action.song]?.takeIf { it.playsDirectlyOnTap() } ?: return false
                return m.addPlaylistSong(playlist.id, SongMenuTarget(song, song.tracks.singleOrNull() ?: return false))
            }
            is Action.PauseDownloads -> if (action.paused) m.pauseAllDownloads() else m.resumeAllDownloads()
            is Action.WifiOnly -> m.setDownloadWifiOnly(action.enabled)
            is Action.Video -> {
                if (m.videoModeSelected != action.enabled) m.toggleMusicVideo()
                return m.videoModeSelected == action.enabled
            }
            Action.LoadLyrics -> {
                if (m.currentRecord == null) return false
                m.loadSyncedLyrics()
                m.loadWordLyrics()
            }
        }
        return true
    }
}
