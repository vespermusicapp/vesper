package `in`.nishantapps.vesper.core.state

import androidx.compose.runtime.snapshotFlow
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.data.downloads.DownloadQuality
import `in`.nishantapps.vesper.playback.video.MusicVideoPhase
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.channels.awaitClose
import android.app.Application
import android.content.SharedPreferences
import `in`.nishantapps.vesper.playback.bufferingPreferences
import `in`.nishantapps.vesper.playback.ADAPTIVE_BUFFERING_KEY
import `in`.nishantapps.vesper.playback.NETWORK_RECOVERY_KEY
import `in`.nishantapps.vesper.playback.DATA_SAVER_KEY
import `in`.nishantapps.vesper.playback.DATA_SAVER_LOW_KEY
import vesper.core.MediaPort
import vesper.sdk.*
import vesper.sdk.ui.UiPlayerLayout
import vesper.sdk.ui.UiMiniLayout
import `in`.nishantapps.vesper.ui.player.PlayerLayout
import `in`.nishantapps.vesper.ui.player.LyricFont
import `in`.nishantapps.vesper.ui.player.LyricAlignment
import `in`.nishantapps.vesper.ui.player.LyricHighlight
import `in`.nishantapps.vesper.ui.navigation.MiniPlayerStyle
import `in`.nishantapps.vesper.ui.theme.BackgroundMode
import java.util.UUID

internal class MediaSdkAdapter(private val m: RoomModel) : MediaPort {
    private val selections = LinkedHashMap<String, Record>()
    private data class Cursor(val query: String, val kind: MediaKind?, val online: Boolean, val next: String)
    private val cursors = LinkedHashMap<String, Cursor>()
    private val transferTokens = LinkedHashMap<String, String>()
    private val playlistRevisions = LinkedHashMap<String, Pair<List<String>, String>>()
    private var revision = m.youtubeAccountRevision
    private fun invalidate() {
        if (revision != m.youtubeAccountRevision) {
            selections.clear()
            cursors.clear()
            transferTokens.clear()
            playlistRevisions.clear()
            revision = m.youtubeAccountRevision
        }
    }
    private fun kind(record: Record): MediaKind = when {
        record.isNativePlaylist || record.isGeneratedMix -> MediaKind.PLAYLIST
        record.remoteKind != null -> MediaKind.valueOf(record.remoteKind.name)
        record.tracks.size == 1 -> MediaKind.SONG
        else -> MediaKind.OTHER
    }
    private fun item(record: Record): MediaItem {
        invalidate()
        val key = selections.entries.firstOrNull { it.value.id == record.id }?.key ?: UUID.randomUUID().toString()
        selections.remove(key)
        selections[key] = record
        if (selections.size > 1024) selections.remove(selections.keys.first())
        return MediaItem(key, record.title.take(256), record.artist.take(256), record.tracks.size, kind(record),
            record.tracks.singleOrNull()?.seconds?.toLong()?.times(1000),
            record.artUri != null || record.art != 0, record.id in m.liked, m.isPinned(record),
            record.id in m.downloadedSourceIds || record.id in m.appDownloadedIds,
            record.isNativePlaylist, record.isGeneratedMix)
    }
    private fun record(token: String): Record? {
        invalidate()
        val selected = selections[token] ?: return null
        return if (selected.isNativePlaylist) m.nativePlaylistRecords.firstOrNull { it.id == selected.id } else selected
    }
    private fun playlistRevision(record: Record): String {
        val ids = record.tracks.map { it.id }
        val existing = playlistRevisions[record.id]
        if (existing?.first == ids) return existing.second
        val next = UUID.randomUUID().toString()
        playlistRevisions[record.id] = ids to next
        if (playlistRevisions.size > 100) playlistRevisions.remove(playlistRevisions.keys.first())
        return next
    }
    private fun song(parent: Record, track: Track): Record {
        val row = parent.forQueueTrack(track)
        val remote = track.isRemoteTrack
        val video = track.id.removePrefix("yt-track-")
        return row.copy(id = if (remote) "yt-song-$video" else track.id, title = track.title,
            remoteKind = if (remote) YouTubeKind.SONG else null,
            remoteId = if (remote) video else null, remoteParams = null)
    }
    private fun sections(rows: List<`in`.nishantapps.vesper.data.catalog.YouTubeSection>): List<MediaSection> =
        rows.take(12).map { MediaSection(it.title.take(256), it.subtitle.take(256),
            it.records.filterNot { r -> r.isDemo }.take(20).map(::item)) }
    override val discoveryStatus = snapshotFlow {
        DiscoveryStatus(m.remoteHomeLoading, m.homeMoreLoading, m.homeContinuation != null, m.remoteHomeError != null)
    }
    override val recommendations = snapshotFlow {
        RecommendationStatus(m.canLoadRecommendations, m.remoteQueueLoading, m.remoteQueueError != null)
    }
    private fun markers() = listOf(m.youtubeAccountRevision, m.liked, m.downloadedSourceIds, m.downloadedIds, m.speedDialPins)
    override val homeSections = snapshotFlow { m.remoteHomeSections to markers() }
        .map { (rows, state) -> if (state.first() == m.youtubeAccountRevision) sections(rows) else emptyList() }
    override val currentItem = snapshotFlow {
        val parent = m.currentRecord
        val row = parent?.let { r -> r.tracks.getOrNull(m.trackIndex)?.let { song(r, it) } }
        row to markers()
    }.map { (row, state) -> if (state.first() == m.youtubeAccountRevision) row?.let(::item) else null }
    override suspend fun searchPage(query: String, kind: MediaKind?, online: Boolean, cursor: String?): SearchPage? {
        invalidate()
        val next = if (cursor != null) {
            val saved = cursors[cursor] ?: return null
            if (saved.query != query || saved.kind != kind || saved.online != online) return null
            saved.next
        } else null
        if (kind == MediaKind.OTHER) return null
        val before = revision
        val page = m.sdkSearchCatalog(query, kind?.let { YouTubeKind.valueOf(it.name) }, online, next)
        invalidate()
        if (before != revision) return null
        val token = page.continuation?.takeUnless { it == next }?.let {
            val key = UUID.randomUUID().toString()
            cursors[key] = Cursor(query, kind, online, it)
            if (cursors.size > 32) cursors.remove(cursors.keys.first())
            key
        }
        return SearchPage(page.records.filterNot { it.isDemo }.take(40).map(::item), token)
    }
    override suspend fun collection(token: String, offset: Int, limit: Int): CollectionPage? {
        val selected = record(token) ?: return null
        val before = revision
        val loaded = m.sdkCollection(selected) ?: return null
        invalidate()
        if (before != revision || offset > loaded.tracks.size) return null
        val summary = item(loaded)
        val tracks = loaded.tracks.drop(offset).take(limit).map { item(song(loaded, it)) }
        val playlist = m.nativePlaylists.firstOrNull { it.id == loaded.id }
        return CollectionPage(summary, offset, loaded.tracks.size, tracks,
            if (offset == 0) sections(loaded.remoteSections) else emptyList(),
            playlist?.description, playlist?.let { playlistRevision(loaded) })
    }
    override suspend fun artwork(token: String, edge: Int): Artwork? {
        val selected = record(token) ?: return null
        val before = revision
        val image = m.sdkArtwork(selected, edge)
        invalidate()
        return image.takeIf { before == revision }
    }
    override val downloadSettings = snapshotFlow {
        DownloadSettings(DownloadTier.valueOf(m.downloadQuality.name), m.downloadWifiOnly, m.autoDownloadLiked,
            m.smartDownloadsEnabled, m.smartDownloadLimit, m.downloadsPausedAll)
    }
    override val downloadUsage = snapshotFlow {
        val u = m.downloadStorage
        DownloadUsage(u.audioBytes, u.coverBytes, u.lyricBytes, u.partialBytes)
    }
    override fun transfers(offset: Int, limit: Int) = snapshotFlow {
        val activeIds = m.downloadActiveIds
        val tasks = m.downloadTasks
        val rows = tasks.drop(offset).take(limit).map { task ->
            val progress = m.downloadProgressById[task.id]
            task.id to DownloadEntry("", task.title.take(256), task.artist.take(256), TransferState.valueOf(task.state(activeIds).name),
                DownloadTier.valueOf(task.quality.name), progress?.bytes ?: task.bytesDone,
                progress?.total ?: task.bytesTotal, progress?.bytesPerSecond ?: 0)
        }
        Triple(m.youtubeAccountRevision, tasks.map { it.id }.toSet(), rows)
    }.map { (version, ids, rows) ->
        invalidate()
        if (version != revision) emptyList() else {
            transferTokens.keys.retainAll(ids)
            rows.map { (id, row) -> row.copy(token = transferTokens.getOrPut(id) { UUID.randomUUID().toString() }) }
        }
    }
    override val timedLyrics = snapshotFlow {
        val id = m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id
        val doc = id?.let { m.playerLyricDocument(it) }
        val rich = doc?.rich?.lines.orEmpty()
        val lines = doc?.cues.orEmpty().take(300).mapIndexed { index, cue ->
            val text = cue.text.take(512)
            val detail = rich.getOrNull(index)?.takeIf { it.cue == cue }
            TimedLine(cue.startOffsetMs, cue.startOffsetMs + cue.durationMs, text,
                detail?.words.orEmpty().take(128).filter { it.from in 0..text.length && it.to in it.from..text.length }
                    .map { WordTiming(it.from, it.to, it.startMs, it.endMs) },
                detail?.translation?.take(512), detail?.romanization?.take(512))
        }
        val position = m.position
        TimedLyrics(lines, id?.let { m.lyricClock(it) } ?: position,
            id != null && (m.wordLyricsLoadingFor(id) || m.syncedLoadingFor(id)))
    }
    override val video = snapshotFlow {
        val v = m.musicVideo
        // Model position is observable; ExoPlayer getters alone are not Compose state.
        val audioClock = m.position
        VideoState(m.videoModeSelected, v.isOpen, v.phase == MusicVideoPhase.LOADING,
            v.isOpen && m.playing, if (v.isOpen) v.positionMs else audioClock, v.durationMs)
    }
    override fun browse(shelf: Shelf, offset: Int, limit: Int) = snapshotFlow {
        val rows = when (shelf) {
            Shelf.DISCOVER -> m.remoteExplore?.newReleaseAlbums.orEmpty().ifEmpty {
                m.remoteHome + m.remoteHomeSections.flatMap { it.records }
            }
            Shelf.MIXES -> m.dailyMixRecords
            Shelf.LIKED -> m.records.filter { it.id in m.liked }
            Shelf.RECENT -> m.recentlyPlayedSongs
            Shelf.PLAYLISTS -> m.nativePlaylistRecords
            Shelf.DEVICE -> m.deviceRecords
            Shelf.DOWNLOADS -> m.downloadedRecords
            Shelf.PINNED -> m.speedDialRecords
            Shelf.RELATED -> m.remoteRelatedRecords
            Shelf.HISTORY -> m.listeningHistory.map { it.record }
        }
        Triple(m.youtubeAccountRevision, rows.asSequence().filterNot { it.isDemo }.distinctBy { it.id }
            .drop(offset).take(limit).toList(), markers())
    }.map { (version, rows, _) -> if (version == m.youtubeAccountRevision) rows.map(::item) else emptyList() }
        .onStart {
            if (shelf == Shelf.DISCOVER && m.includesYouTube && !m.remoteExploreLoading) m.loadRemoteExplore()
        }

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
    private val engineContext = m.getApplication<Application>()
    private val enginePrefs = bufferingPreferences(engineContext)
    private fun engineSnapshot() = EnginePreferences(
        adaptiveBuffering = enginePrefs.getBoolean(ADAPTIVE_BUFFERING_KEY, true),
        networkRecovery = enginePrefs.getBoolean(NETWORK_RECOVERY_KEY, true),
        dataSaver = enginePrefs.getBoolean(DATA_SAVER_KEY, false),
        lowerStreamingQuality = enginePrefs.getBoolean(DATA_SAVER_LOW_KEY, true))
    private val engineChanges = callbackFlow<EnginePreferences> {
        val keys = setOf(ADAPTIVE_BUFFERING_KEY, NETWORK_RECOVERY_KEY, DATA_SAVER_KEY, DATA_SAVER_LOW_KEY)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in keys) trySend(engineSnapshot())
        }
        enginePrefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(engineSnapshot())
        awaitClose { enginePrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()
    override val settings = snapshotFlow {
        val bg = m.backgroundPreferences
        val lyrics = m.lyricsAppearance
        Preferences(m.downloadWifiOnly, m.deviceIndexEnabled, m.deviceIndexPermission, m.deviceIndexBusy,
            UiAppearanceSettings(
                player = UiPlayerLayout.valueOf(m.playerLayout.name), mini = UiMiniLayout.valueOf(m.miniPlayerStyle.name),
                background = BackgroundStyle.valueOf(bg.mode.name), solid = bg.solid, gradient = bg.gradient.take(8),
                angle = bg.angle, fullRefraction = bg.fullRefraction, motion = m.motionBackground,
                lyricFont = LyricsFontStyle.valueOf(lyrics.font.name), lyricSize = lyrics.size,
                lyricAlign = LyricsAlignStyle.valueOf(lyrics.alignment.name), lyricBlurTenths = lyrics.blurTenths,
                lyricHighlight = LyricsHighlightStyle.valueOf(lyrics.highlight.name),
                lyricTranslation = lyrics.showTranslation, lyricRomanization = lyrics.showRomanization,
                lyricBackground = lyrics.showBackground))
    }.combine(engineChanges) { preferences, engine -> preferences.copy(engine = engine) }
    override fun execute(action: Action): Boolean {
        invalidate()
        when (action) {
            is Action.Play -> {
                val record = record(action.token) ?: return false
                if (!m.ready || record.tracks.isEmpty()) return false
                m.play(record)
            }
            is Action.Like -> {
                val record = record(action.token) ?: return false
                if ((record.id in m.liked) != action.liked) m.toggleLike(record)
            }
            is Action.CreatePlaylist -> return m.createPlaylist(action.title.trim()) != null
            is Action.AddToPlaylist -> {
                val playlist = record(action.playlist)?.takeIf { it.isNativePlaylist } ?: return false
                val song = record(action.song)?.takeIf { it.playsDirectlyOnTap() } ?: return false
                return m.addPlaylistSong(playlist.id, SongMenuTarget(song, song.tracks.singleOrNull() ?: return false))
            }
            is Action.PauseDownloads -> if (action.paused) m.pauseAllDownloads() else m.resumeAllDownloads()
            is Action.WifiOnly -> m.setDownloadWifiOnly(action.enabled)
            is Action.SetEnginePreferences -> {
                val p = action.patch
                val dataSaverChanged = p.dataSaver?.let { it != engineSnapshot().dataSaver } == true
                val editor = enginePrefs.edit()
                p.adaptiveBuffering?.let { editor.putBoolean(ADAPTIVE_BUFFERING_KEY, it) }
                p.networkRecovery?.let { editor.putBoolean(NETWORK_RECOVERY_KEY, it) }
                p.dataSaver?.let { editor.putBoolean(DATA_SAVER_KEY, it) }
                p.lowerStreamingQuality?.let { editor.putBoolean(DATA_SAVER_LOW_KEY, it) }
                editor.apply()
                if (dataSaverChanged) `in`.nishantapps.vesper.data.downloads.DownloadQueue.start(engineContext)
            }
            is Action.SetAppearance -> {
                val patch = action.patch
                patch.player?.let { m.updatePlayerLayout(PlayerLayout.valueOf(it.name)) }
                patch.mini?.let { m.updateMiniPlayerStyle(MiniPlayerStyle.valueOf(it.name)) }
                patch.motion?.let(m::updateMotionBackground)
                val oldBg = m.backgroundPreferences
                val nextBg = oldBg.copy(
                    mode = patch.background?.let { BackgroundMode.valueOf(it.name) } ?: oldBg.mode,
                    solid = patch.solid ?: oldBg.solid, gradient = patch.gradient?.toList() ?: oldBg.gradient,
                    angle = patch.angle ?: oldBg.angle, fullRefraction = patch.fullRefraction ?: oldBg.fullRefraction)
                if (nextBg != oldBg) m.updateBackgroundPreferences(nextBg)
                val oldLyrics = m.lyricsAppearance
                val nextLyrics = oldLyrics.copy(
                    font = patch.lyricFont?.let { LyricFont.valueOf(it.name) } ?: oldLyrics.font,
                    size = patch.lyricSize ?: oldLyrics.size,
                    alignment = patch.lyricAlign?.let { LyricAlignment.valueOf(it.name) } ?: oldLyrics.alignment,
                    blurTenths = patch.lyricBlurTenths ?: oldLyrics.blurTenths,
                    highlight = patch.lyricHighlight?.let { LyricHighlight.valueOf(it.name) } ?: oldLyrics.highlight,
                    showTranslation = patch.lyricTranslation ?: oldLyrics.showTranslation,
                    showRomanization = patch.lyricRomanization ?: oldLyrics.showRomanization,
                    showBackground = patch.lyricBackground ?: oldLyrics.showBackground)
                if (nextLyrics != oldLyrics) m.updateLyricsAppearance(nextLyrics)
            }
            is Action.Video -> {
                if (m.videoModeSelected != action.enabled) m.toggleMusicVideo()
                return m.videoModeSelected == action.enabled
            }
            Action.LoadLyrics -> {
                if (m.currentRecord == null) return false
                m.loadSyncedLyrics()
                m.loadWordLyrics()
            }
            is Action.PlayAt -> {
                val r = record(action.token) ?: return false
                if (!m.ready || action.index !in r.tracks.indices ||
                    (r.isNativePlaylist && playlistRevision(r) != action.revision)) return false
                m.play(r, action.index, action.shuffled)
            }
            is Action.Enqueue -> {
                val r = record(action.token) ?: return false
                if (r.tracks.isEmpty() || !m.ready) return false
                val old = m.currentRecord?.tracks
                if (r.playsDirectlyOnTap() && r.tracks.size == 1) m.enqueueSong(SongMenuTarget(r, r.tracks.single()), action.next)
                else m.enqueueCollection(r, action.next)
                return m.currentRecord?.tracks != old
            }
            is Action.RenamePlaylist -> {
                val r = record(action.token)?.takeIf { it.isNativePlaylist } ?: return false
                return m.renamePlaylist(r.id, action.title, action.description)
            }
            is Action.RemovePlaylistTrack -> {
                val p = record(action.playlist)?.takeIf { it.isNativePlaylist } ?: return false
                val song = record(action.song)?.tracks?.singleOrNull() ?: return false
                if (playlistRevision(p) != action.revision || p.tracks.none { it.id == song.id }) return false
                m.removePlaylistSong(p.id, song.id)
                return m.nativePlaylists.firstOrNull { it.id == p.id }?.tracks?.none { it.id == song.id } == true
            }
            is Action.MovePlaylistTrack -> {
                val p = record(action.playlist)?.takeIf { it.isNativePlaylist } ?: return false
                if (playlistRevision(p) != action.revision) return false
                return m.movePlaylistSong(p.id, action.from, action.to)
            }
            is Action.DeletePlaylist -> {
                val r = record(action.token)?.takeIf { it.isNativePlaylist } ?: return false
                m.deletePlaylist(r.id)
                return m.nativePlaylists.none { it.id == r.id }
            }
            is Action.Pin -> {
                val r = record(action.token) ?: return false
                if (m.isPinned(r) != action.pinned) m.toggleSpeedDial(r)
                return m.isPinned(r) == action.pinned
            }
            is Action.SaveMix -> return m.saveMix(record(action.token) ?: return false)
            is Action.Download -> {
                val r = record(action.token) ?: return false
                if (!FeatureFlags.DOWNLOADS || r.tracks.isEmpty()) return false
                if (r.playsDirectlyOnTap() && r.tracks.size == 1) m.saveOfflineCopy(r)
                else m.downloadCollection(r)
            }
            is Action.DeleteDownload -> {
                val r = record(action.token) ?: return false
                if (r.id !in m.appDownloadedIds && r.id !in m.downloadedSourceIds) return false
                m.removeSongDownload(r)
            }
            is Action.Transfer -> {
                val id = transferTokens.entries.firstOrNull { it.value == action.token }?.key ?: return false
                if (m.downloadTasks.none { it.id == id }) return false
                when (action.command) {
                    TransferCommand.PAUSE -> m.pauseDownload(id)
                    TransferCommand.RESUME -> m.resumeDownload(id)
                    TransferCommand.CANCEL -> m.cancelQueuedDownload(id)
                    TransferCommand.RETRY -> m.retryFailedDownload(id)
                    TransferCommand.MOVE_TO_FRONT -> m.moveDownloadToFront(id)
                }
            }
            is Action.SetDownloadSettings -> {
                val next = action.settings
                if (m.downloadQuality.name != next.quality.name) m.setDownloadQuality(DownloadQuality.valueOf(next.quality.name))
                if (m.downloadWifiOnly != next.wifiOnly) m.setDownloadWifiOnly(next.wifiOnly)
                if (m.autoDownloadLiked != next.autoLiked) m.setAutoDownloadLiked(next.autoLiked)
                if (m.smartDownloadLimit != next.smartLimit) m.setSmartDownloadLimit(next.smartLimit)
                if (m.smartDownloadsEnabled != next.smart) m.setSmartDownloadsEnabled(next.smart)
                if (m.downloadsPausedAll != next.paused) {
                    if (next.paused) m.pauseAllDownloads() else m.resumeAllDownloads()
                }
            }
            Action.RetryDownloads -> m.retryAllDownloads()
            Action.ClearFailedDownloads -> m.clearFailedDownloads()
            Action.ClearDownloadQueue -> m.clearDownloadQueue()
            is Action.SeekLyric -> {
                val duration = if (m.musicVideo.isOpen) m.musicVideo.durationMs else m.lyricAudioDuration()
                if (m.currentRecord == null || action.positionMs > duration) return false
                m.seekLyricTime(action.positionMs)
            }
            is Action.KeepLyrics -> {
                val id = m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id ?: return false
                if (action.keep) m.keepLyricsOffline(id) else m.removeOfflineLyrics(id)
            }
            Action.RefreshHome -> m.sdkRefreshHome()
            Action.MoreHome -> m.loadMoreHome()
            Action.LoadRecommendations -> m.loadMoreRemoteQueue()
            Action.RetryRecommendations -> m.retryQueueRecommendations()
            Action.RefreshDeviceLibrary -> m.refreshDeviceMusicAccess()

        }
        return true
    }
}
