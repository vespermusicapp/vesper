package vesper.sdk

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

const val SDK_VERSION = 2

/** Tokens are scoped to one session. Re-query after an expired selection. */
data class MediaItem(val token: String, val title: String, val artist: String, val tracks: Int)
enum class Shelf { DISCOVER, MIXES, RECENT, LIKED, PLAYLISTS, DEVICE, DOWNLOADS }
data class Downloads(val active: Int, val queued: Int, val paused: Int, val failed: Int)
data class LyricLine(val timeMs: Long, val text: String)
data class Lyrics(val lines: List<LyricLine>, val plain: String)
data class Preferences(val downloadWifiOnly: Boolean)
enum class AccountStatus { CONNECTED, DISCONNECTED, BUSY }

sealed interface Action {
    data class Play(val token: String) : Action
    data class Like(val token: String, val liked: Boolean) : Action
    data class CreatePlaylist(val title: String) : Action
    data class AddToPlaylist(val playlist: String, val song: String) : Action
    data class PauseDownloads(val paused: Boolean) : Action
    data class WifiOnly(val enabled: Boolean) : Action
    data class Video(val enabled: Boolean) : Action
    data object LoadLyrics : Action
}

interface MediaApi {
    val grants: Set<Capability>
    /** Eager, redacted player state. Starts at NOT_READY and ends at CLOSED. */
    val nowPlaying: StateFlow<Reply<Playback>>
    val downloads: Flow<Reply<Downloads>>
    val lyrics: Flow<Reply<Lyrics>>
    val videoOpen: Flow<Reply<Boolean>>
    val account: Flow<Reply<AccountStatus>>
    val settings: Flow<Reply<Preferences>>
    fun browse(shelf: Shelf, offset: Int = 0, limit: Int = 25): Flow<Reply<List<MediaItem>>>
    suspend fun search(query: String, online: Boolean = false): Reply<List<MediaItem>>
    suspend fun send(action: Action): Reply<Unit>
}
