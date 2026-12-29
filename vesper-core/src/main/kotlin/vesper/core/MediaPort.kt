package vesper.core

import kotlinx.coroutines.flow.*
import vesper.sdk.*

/** Each grant set gets a separate adapter and opaque selection table. */
interface MediaPort {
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
    Shelf.DISCOVER, Shelf.MIXES -> Capability.DISCOVERY_READ
    Shelf.DOWNLOADS -> Capability.DOWNLOAD_READ
    else -> Capability.LIBRARY_READ
}

internal fun Action.permissions() = when (this) {
    is Action.Play -> setOf(Capability.PLAYER_CONTROL)
    is Action.CreatePlaylist, is Action.AddToPlaylist -> setOf(Capability.LIBRARY_EDIT)
    is Action.Like -> setOf(Capability.LIBRARY_EDIT, Capability.DOWNLOAD_CONTROL)
    is Action.PauseDownloads -> setOf(Capability.DOWNLOAD_CONTROL)
    is Action.WifiOnly -> setOf(Capability.SETTINGS_EDIT)
    is Action.Video -> setOf(Capability.VIDEO_CONTROL)
    Action.LoadLyrics -> setOf(Capability.LYRICS_READ)
}

internal fun String.validInput(max: Int) = isNotBlank() && length <= max && none { it.isISOControl() }
internal fun Action.valid() = when (this) {
    is Action.Play -> token.validInput(64)
    is Action.CreatePlaylist -> title.validInput(100)
    is Action.AddToPlaylist -> playlist.validInput(64) && song.validInput(64)
    is Action.Like -> token.validInput(64)
    else -> true
}
