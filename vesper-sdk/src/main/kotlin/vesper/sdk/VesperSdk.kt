package vesper.sdk

import kotlinx.coroutines.flow.Flow

/** Public, transport-independent contract. Only the trusted host may grant capabilities. */
interface VesperSdk {
    val version: Int
    val player: PlayerApi
    val queue: QueueApi
}

enum class Capability { PLAYER_READ, PLAYER_CONTROL, QUEUE_READ, QUEUE_EDIT }

enum class Failure { DENIED, CLOSED, NOT_READY, NO_TRACK, INVALID_ARGUMENT, STALE_QUEUE, REJECTED }

sealed interface Reply<out T> {
    data class Value<T>(val data: T) : Reply<T>
    data class Error(val reason: Failure) : Reply<Nothing>
}

/** No provider URLs, Android objects, filesystem paths or credentials. */
data class Song(val title: String, val artist: String)
data class Playback(val song: Song?, val playing: Boolean, val buffering: Boolean, val ready: Boolean)
data class Progress(val positionMs: Long, val durationMs: Long)

enum class Transport { TOGGLE, PREVIOUS, NEXT, TOGGLE_SHUFFLE, CYCLE_REPEAT }

interface PlayerApi {
    val playback: Flow<Reply<Playback>>
    val progress: Flow<Reply<Progress>>
    suspend fun send(command: Transport): Reply<Unit>
    suspend fun seekTo(positionMs: Long): Reply<Unit>
}

/** Indexes identify occurrences, including duplicates, only within the returned revision. */
data class QueuePage(
    val revision: String, val current: Int, val total: Int,
    val offset: Int, val songs: List<Song>
)

sealed interface QueueCommand {
    data class Play(val index: Int) : QueueCommand
    data class Move(val from: Int, val to: Int) : QueueCommand
    data class Remove(val index: Int) : QueueCommand
    data object ClearUpcoming : QueueCommand
}

interface QueueApi {
    val revisions: Flow<Reply<String>>
    suspend fun page(offset: Int = 0, limit: Int = 25, revision: String? = null): Reply<QueuePage>
    suspend fun send(revision: String, command: QueueCommand): Reply<Unit>
}
