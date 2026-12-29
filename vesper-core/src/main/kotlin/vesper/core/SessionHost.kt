package vesper.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import vesper.sdk.*

/** Host-owned backend. Reads and commands run on the supplied serial dispatcher. */
interface PlaybackPort {
    val playback: Flow<Playback>
    val progress: Flow<Progress>
    val revisions: Flow<String>
    fun ready(): Boolean
    fun hasTrack(): Boolean
    fun durationMs(): Long
    fun transport(command: Transport)
    fun seekTo(positionMs: Long)
    fun queue(): QueueView
    fun edit(command: QueueCommand): Boolean
}

interface QueueView {
    val revision: String
    val current: Int
    val total: Int
    fun song(index: Int): Song
}

/** Give a client only Session.api. Keep the host and revocation handle private. */
class SessionHost(private val port: PlaybackPort, private val dispatcher: CoroutineDispatcher) : AutoCloseable {
    private val lock = Any()
    private val clients = mutableSetOf<Session>()
    private var closed = false

    fun open(grants: Set<Capability> = emptySet()): Session = synchronized(lock) {
        check(!closed)
        Session(grants.toSet()).also { clients.add(it) }
    }

    override fun close() = synchronized(lock) {
        closed = true
        clients.toList().forEach { it.close() }
    }

    inner class Session internal constructor(private val grants: Set<Capability>) : AutoCloseable {
        private val revoked = MutableStateFlow(false)

        override fun close() = synchronized(lock) {
            revoked.value = true
            clients.remove(this)
            Unit
        }

        private fun denied(required: Set<Capability>): Reply.Error? = when {
            revoked.value -> Reply.Error(Failure.CLOSED)
            !grants.containsAll(required) -> Reply.Error(Failure.DENIED)
            else -> null
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        private fun <T> observe(capability: Capability, source: () -> Flow<T>): Flow<Reply<T>> =
            revoked.flatMapLatest { ended ->
                when {
                    ended -> flowOf(Reply.Error(Failure.CLOSED))
                    capability !in grants -> flowOf(Reply.Error(Failure.DENIED))
                    else -> source().distinctUntilChanged().map { Reply.Value(it) }
                }
            }.flowOn(dispatcher).buffer(0).map { if (revoked.value) Reply.Error(Failure.CLOSED) else it }
                .distinctUntilChanged().transformWhile {
                    emit(it)
                    it !is Reply.Error
                }

        private suspend fun <T> call(vararg needed: Capability, action: () -> Reply<T>): Reply<T> =
            withContext(dispatcher) { synchronized(lock) { denied(needed.toSet()) ?: action() } }

        private fun unavailable(): Reply.Error? = when {
            !port.ready() -> Reply.Error(Failure.NOT_READY)
            !port.hasTrack() -> Reply.Error(Failure.NO_TRACK)
            else -> null
        }

        private val controls = object : PlayerApi {
            override val playback = observe(Capability.PLAYER_READ) { port.playback }
            override val progress = observe(Capability.PLAYER_READ) { port.progress }
            override suspend fun send(command: Transport) = call(Capability.PLAYER_CONTROL) {
                unavailable() ?: Reply.Value(port.transport(command))
            }
            override suspend fun seekTo(positionMs: Long) = call(Capability.PLAYER_CONTROL) {
                unavailable()?.let { return@call it }
                val duration = port.durationMs()
                if (duration <= 0 || positionMs !in 0..duration) Reply.Error(Failure.INVALID_ARGUMENT)
                else Reply.Value(port.seekTo(positionMs))
            }
        }

        private val queueApi = object : QueueApi {
            override val revisions = observe(Capability.QUEUE_READ) { port.revisions }
            override suspend fun page(offset: Int, limit: Int, revision: String?) = call(Capability.QUEUE_READ) {
                if (limit !in 1..50 || offset < 0) return@call Reply.Error(Failure.INVALID_ARGUMENT)
                val q = port.queue()
                if (revision != null && revision != q.revision) return@call Reply.Error(Failure.STALE_QUEUE)
                if (offset > q.total) return@call Reply.Error(Failure.INVALID_ARGUMENT)
                val songs = List(minOf(limit, q.total - offset)) { q.song(offset + it) }
                Reply.Value(QueuePage(q.revision, q.current, q.total, offset, songs))
            }

            override suspend fun send(revision: String, command: QueueCommand): Reply<Unit> {
                val permission = if (command is QueueCommand.Play) Capability.PLAYER_CONTROL else Capability.QUEUE_EDIT
                return call(Capability.QUEUE_READ, permission) {
                    unavailable()?.let { return@call it }
                    val q = port.queue()
                    if (revision != q.revision) return@call Reply.Error(Failure.STALE_QUEUE)
                    val upcoming = (q.current + 1) until q.total
                    val valid = when (command) {
                        is QueueCommand.Play -> command.index in 0 until q.total
                        is QueueCommand.Move -> command.from in upcoming && command.to in upcoming && command.from != command.to
                        is QueueCommand.Remove -> command.index in upcoming
                        QueueCommand.ClearUpcoming -> !upcoming.isEmpty()
                    }
                    when {
                        !valid -> Reply.Error(Failure.INVALID_ARGUMENT)
                        !port.edit(command) -> Reply.Error(Failure.REJECTED)
                        else -> Reply.Value(Unit)
                    }
                }
            }
        }

        val api: VesperSdk = object : VesperSdk {
            override val version = 1
            override val player: PlayerApi = controls
            override val queue: QueueApi = queueApi
        }
    }
}
