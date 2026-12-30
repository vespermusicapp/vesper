package vesper.core

import kotlinx.coroutines.flow.*
import vesper.sdk.*

/** Each grant set gets a separate adapter and opaque selection table. */
interface MediaPort {
    val discoveryStatus: Flow<DiscoveryStatus>
    val recommendations: Flow<RecommendationStatus>
    val homeSections: Flow<List<MediaSection>>
    val currentItem: Flow<MediaItem?>
    val downloadSettings: Flow<DownloadSettings>
    val downloadUsage: Flow<DownloadUsage>
    val timedLyrics: Flow<TimedLyrics>
    val video: Flow<VideoState>
    fun transfers(offset: Int, limit: Int): Flow<List<DownloadEntry>>
    suspend fun searchPage(query: String, kind: MediaKind?, online: Boolean, cursor: String?): SearchPage?
    suspend fun collection(token: String, offset: Int, limit: Int): CollectionPage?
    suspend fun artwork(token: String, edge: Int): Artwork?
    val downloads: Flow<Downloads>
    val lyrics: Flow<Lyrics>
    val videoOpen: Flow<Boolean>
    val account: Flow<AccountStatus>
    val settings: Flow<Preferences>
    fun browse(shelf: Shelf, offset: Int, limit: Int): Flow<List<MediaItem>>
    suspend fun search(term: String, online: Boolean): List<MediaItem>
    fun execute(action: Action): Boolean
}

internal fun Shelf.permission() = when (this) {
    Shelf.DISCOVER, Shelf.MIXES, Shelf.RELATED -> Capability.DISCOVERY_READ
    Shelf.DOWNLOADS -> Capability.DOWNLOAD_READ
    else -> Capability.LIBRARY_READ
}

internal fun Action.permissions() = when (this) {
    is Action.Play -> setOf(Capability.PLAYER_CONTROL)
    is Action.CreatePlaylist, is Action.AddToPlaylist -> setOf(Capability.LIBRARY_EDIT)
    is Action.Like -> setOf(Capability.LIBRARY_EDIT, Capability.DOWNLOAD_CONTROL)
    is Action.PauseDownloads -> setOf(Capability.DOWNLOAD_CONTROL)
    is Action.WifiOnly, is Action.SetAppearance, is Action.SetEnginePreferences -> setOf(Capability.SETTINGS_EDIT)
    is Action.Video -> setOf(Capability.VIDEO_CONTROL)
    Action.LoadLyrics -> setOf(Capability.LYRICS_READ)
    is Action.PlayAt -> setOf(Capability.PLAYER_CONTROL)
    is Action.Enqueue -> setOf(Capability.QUEUE_EDIT, Capability.PLAYER_CONTROL)
    is Action.RenamePlaylist, is Action.RemovePlaylistTrack, is Action.MovePlaylistTrack,
    is Action.DeletePlaylist, is Action.Pin, is Action.SaveMix -> setOf(Capability.LIBRARY_EDIT)
    is Action.Download, is Action.DeleteDownload, is Action.Transfer,
    Action.RetryDownloads, Action.ClearFailedDownloads, Action.ClearDownloadQueue -> setOf(Capability.DOWNLOAD_CONTROL)
    is Action.SetDownloadSettings -> setOf(Capability.SETTINGS_EDIT, Capability.DOWNLOAD_CONTROL)
    is Action.SeekLyric -> setOf(Capability.PLAYER_CONTROL, Capability.LYRICS_READ)
    is Action.KeepLyrics -> setOf(Capability.LYRICS_READ, Capability.DOWNLOAD_CONTROL)
    Action.RefreshHome, Action.MoreHome -> setOf(Capability.DISCOVERY_READ)
    Action.LoadRecommendations, Action.RetryRecommendations -> setOf(Capability.QUEUE_EDIT, Capability.DISCOVERY_READ)
    Action.RefreshDeviceLibrary -> setOf(Capability.LIBRARY_READ)
}

internal fun String.validInput(max: Int) = isNotBlank() && length <= max && none { it.isISOControl() }
internal fun Action.valid() = when (this) {
    is Action.Play -> token.validInput(64)
    is Action.CreatePlaylist -> title.validInput(100)
    is Action.AddToPlaylist -> playlist.validInput(64) && song.validInput(64)
    is Action.Like -> token.validInput(64)
    is Action.PlayAt -> token.validInput(64) && index in 0..149 && revision?.validInput(64) != false
    is Action.Enqueue -> token.validInput(64)
    is Action.RenamePlaylist -> token.validInput(64) && title.validInput(100) &&
        description.length <= 1000 && description.none { it.isISOControl() }
    is Action.RemovePlaylistTrack -> playlist.validInput(64) && song.validInput(64) && revision.validInput(64)
    is Action.MovePlaylistTrack -> playlist.validInput(64) && revision.validInput(64) && from in 0..149 && to in 0..149 && from != to
    is Action.DeletePlaylist -> token.validInput(64)
    is Action.Pin -> token.validInput(64)
    is Action.SaveMix -> token.validInput(64)
    is Action.Download -> token.validInput(64)
    is Action.DeleteDownload -> token.validInput(64)
    is Action.Transfer -> token.validInput(64)
    is Action.SetDownloadSettings -> settings.smartLimit in 3..50
    is Action.SetAppearance -> patch != AppearancePatch() &&
        patch.solid?.let { it ushr 24 == 255 } != false &&
        patch.gradient?.let { it.size in 2..8 && it.all { color -> color ushr 24 == 255 } } != false &&
        patch.angle?.let { it in 0..360 } != false &&
        patch.lyricSize?.let { it in 20..40 } != false &&
        patch.lyricBlurTenths?.let { it in 0..40 } != false
    is Action.SetEnginePreferences -> patch != EnginePatch()
    is Action.SeekLyric -> positionMs >= 0
    else -> true
}
