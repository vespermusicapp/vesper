package vesper.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import vesper.sdk.*

/** Host-owned backend. Reads and commands run on the supplied serial dispatcher. */
interface PlaybackPort {
    val streamFormats: Flow<StreamFormats>
    val details: Flow<PlayerDetails>
    val format: Flow<AudioFormat?>
    val sound: Flow<SoundSettings>
    fun command(command: PlayerCommand): Boolean
    fun setSound(settings: SoundSettings): Boolean
    val audio: Flow<AudioState>
    fun setAudio(speed: Float, pitch: Float)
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
class SessionHost(private val port: PlaybackPort, private val dispatcher: CoroutineDispatcher, private val mediaFactory: (() -> MediaPort)? = null) : AutoCloseable {
    private val lock = Any()
    private val clients = mutableSetOf<Session>()
    private var closed = false

    fun open(grants: Set<Capability> = emptySet(), storage: PackStoragePort? = null, hostUi: (HostSurface) -> Boolean = { false }): Session = synchronized(lock) {
        check(!closed)
        Session(grants.toSet(), storage, hostUi).also { clients.add(it); it.start() }
    }

    override fun close() = synchronized(lock) {
        closed = true
        clients.toList().forEach { it.close() }
    }

    inner class Session internal constructor(private val grants: Set<Capability>, private val storagePort: PackStoragePort?, private val hostUi: (HostSurface) -> Boolean) : AutoCloseable {
        private val revoked = MutableStateFlow(false)

        override fun close() = synchronized(lock) {
            revoked.value = true
            state.value = Reply.Error(Failure.CLOSED)
            lifetime.cancel()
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
                    else -> source().distinctUntilChanged().map<T, Reply<T>> { Reply.Value(it) }
                }
            }.catch { error ->
                if (error is CancellationException) throw error
                emit(Reply.Error(if (revoked.value) Failure.CLOSED else Failure.REJECTED))
            }.flowOn(dispatcher).buffer(0).map { if (revoked.value) Reply.Error(Failure.CLOSED) else it }
                .distinctUntilChanged().transformWhile {
                    emit(it)
                    it !is Reply.Error
                }

        private suspend fun <T> call(vararg needed: Capability, action: () -> Reply<T>): Reply<T> =
            withContext(dispatcher) {
                synchronized(lock) {
                    denied(needed.toSet()) ?: try { action() }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { Reply.Error(Failure.REJECTED) }
                }
            }

        private fun unavailable(): Reply.Error? = when {
            !port.ready() -> Reply.Error(Failure.NOT_READY)
            !port.hasTrack() -> Reply.Error(Failure.NO_TRACK)
            else -> null
        }

        private val controls = object : PlayerApi {
            override val streamFormats = observe(Capability.PLAYER_READ) { port.streamFormats }
            override val details = observe(Capability.PLAYER_READ) { port.details }
            override val format = observe(Capability.PLAYER_READ) { port.format }
            override val sound = observe(Capability.AUDIO_SETTINGS_READ) { port.sound }
            override suspend fun setSound(settings: SoundSettings) = call(Capability.AUDIO_SETTINGS_EDIT) {
                if (settings.bands.size != 5) return@call Reply.Error(Failure.INVALID_ARGUMENT)
                val bands = settings.bands.toList()
                val eq = settings.parametric
                if (eq != null && (eq.frequencies.size != 5 || eq.qHundredths.size != 5 ||
                    eq.frequencies.any { it !in 20..20000 } || eq.qHundredths.any { it !in 30..1000 } ||
                    eq.preampDb !in -12..0)) return@call Reply.Error(Failure.INVALID_ARGUMENT)
                val copiedEq = eq?.copy(frequencies = eq.frequencies.toList(), qHundredths = eq.qHundredths.toList())
                if (bands.size != 5 || bands.any { it !in -6..6 } || settings.balance !in -100..100 || settings.crossfadeSeconds !in 0..12)
                    Reply.Error(Failure.INVALID_ARGUMENT)
                else if (port.setSound(settings.copy(bands = bands, parametric = copiedEq))) Reply.Value(Unit) else Reply.Error(Failure.REJECTED)
            }
            override suspend fun command(command: PlayerCommand) = call(Capability.PLAYER_CONTROL) {
                if (command is PlayerCommand.SelectFormat && !command.token.validInput(64)) return@call Reply.Error(Failure.INVALID_ARGUMENT)
                if (command is PlayerCommand.SleepTimer && command.minutes !in 0..60) return@call Reply.Error(Failure.INVALID_ARGUMENT)
                if (command !is PlayerCommand.SleepTimer && command != PlayerCommand.Dismiss) {
                    unavailable()?.let { return@call it }
                }
                if (port.command(command)) Reply.Value(Unit) else Reply.Error(Failure.REJECTED)
            }
            override val audio = observe(Capability.PLAYER_READ) { port.audio }
            override suspend fun setAudio(speed: Float, pitch: Float) = call(Capability.PLAYER_CONTROL) {
                if (speed !in 0.5f..2f || pitch !in 0.75f..1.25f) Reply.Error(Failure.INVALID_ARGUMENT)
                else unavailable() ?: Reply.Value(port.setAudio(speed, pitch))
            }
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

        private val lifetime = CoroutineScope(SupervisorJob() + dispatcher)
        private val state = MutableStateFlow<Reply<Playback>>(
            denied(setOf(Capability.PLAYER_READ)) ?: Reply.Error(Failure.NOT_READY)
        )
        private val backend by lazy { mediaFactory?.invoke() }

        private fun <T> mediaFlow(permission: Capability, source: MediaPort.() -> Flow<T>): Flow<Reply<T>> =
            if (mediaFactory == null) flowOf(denied(setOf(permission)) ?: Reply.Error(Failure.NOT_READY))
            else observe(permission) { checkNotNull(backend).source() }

        private val queries = Semaphore(4)
        // The token itself is issued only after an authorized read, and validated by the session adapter.
        private suspend fun <T : Any> mediaQuery(required: Set<Capability>, operation: suspend MediaPort.() -> T?): Reply<T> =
            withContext(dispatcher) {
                denied(required)?.let { return@withContext it }
                if (!queries.tryAcquire()) return@withContext Reply.Error(Failure.REJECTED)
                try {
                    val service = backend ?: return@withContext Reply.Error(Failure.NOT_READY)
                    val result = service.operation()
                    denied(required) ?: if (result != null) Reply.Value(result) else Reply.Error(Failure.REJECTED)
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { denied(required) ?: Reply.Error(Failure.REJECTED) }
                finally { queries.release() }
            }

        private val mediaApi = object : MediaApi {
            override val discoveryStatus = mediaFlow(Capability.DISCOVERY_READ) { discoveryStatus }
            override val recommendations = mediaFlow(Capability.QUEUE_READ) { recommendations }
            override val homeSections = mediaFlow(Capability.DISCOVERY_READ) { homeSections }
            override val currentItem = mediaFlow(Capability.PLAYER_READ) { currentItem }
            override val downloadSettings = mediaFlow(Capability.SETTINGS_READ) { downloadSettings }
            override val downloadUsage = mediaFlow(Capability.DOWNLOAD_READ) { downloadUsage }
            override val timedLyrics = mediaFlow(Capability.LYRICS_READ) { timedLyrics }
            override val video = mediaFlow(Capability.VIDEO_READ) { video }
            override fun transfers(offset: Int, limit: Int): Flow<Reply<List<DownloadEntry>>> {
                if (offset !in 0..500 || limit !in 1..50) return flowOf(Reply.Error(Failure.INVALID_ARGUMENT))
                return mediaFlow(Capability.DOWNLOAD_READ) { transfers(offset, limit) }
            }
            override suspend fun searchPage(query: String, kind: MediaKind?, online: Boolean, cursor: String?): Reply<SearchPage> {
                if (!query.validInput(200) || cursor?.validInput(64) == false) return Reply.Error(Failure.INVALID_ARGUMENT)
                return mediaQuery(setOf(if (online) Capability.SEARCH_ONLINE else Capability.LIBRARY_READ)) {
                    searchPage(query.trim(), kind, online, cursor)
                }
            }
            override suspend fun collection(token: String, offset: Int, limit: Int): Reply<CollectionPage> {
                if (!token.validInput(64) || offset !in 0..100000 || limit !in 1..50) return Reply.Error(Failure.INVALID_ARGUMENT)
                if (grants.none { it in setOf(Capability.DISCOVERY_READ, Capability.LIBRARY_READ, Capability.SEARCH_ONLINE, Capability.PLAYER_READ, Capability.DOWNLOAD_READ) })
                    return denied(emptySet()) ?: Reply.Error(Failure.DENIED)
                // A collection token is scoped to a previously authorized catalog/library/current item read.
                return mediaQuery(emptySet()) { collection(token, offset, limit) }
            }
            override suspend fun artwork(token: String, edge: Int): Reply<Artwork> {
                if (!token.validInput(64) || edge !in 64..512) return Reply.Error(Failure.INVALID_ARGUMENT)
                return mediaQuery(setOf(Capability.ARTWORK_READ)) {
                    artwork(token, edge)?.takeIf {
                        it.mimeType == "image/jpeg" && it.width in 1..edge && it.height in 1..edge &&
                            it.bytes.size in 1..(256 * 1024)
                    }?.let { it.copy(bytes = it.bytes.copyOf()) }
                }
            }
            override val grants get() = if (revoked.value) emptySet() else this@Session.grants.toSet()
            override val nowPlaying = state.asStateFlow()
            override val downloads = mediaFlow(Capability.DOWNLOAD_READ) { downloads }
            override val lyrics = mediaFlow(Capability.LYRICS_READ) { lyrics }
            override val videoOpen = mediaFlow(Capability.VIDEO_READ) { videoOpen }
            override val account = mediaFlow(Capability.ACCOUNT_STATUS) { account }
            override val settings = mediaFlow(Capability.SETTINGS_READ) { settings }
            override fun browse(shelf: Shelf, offset: Int, limit: Int): Flow<Reply<List<MediaItem>>> {
                if (offset !in 0..100000 || limit !in 1..50) return flowOf(Reply.Error(Failure.INVALID_ARGUMENT))
                return mediaFlow(shelf.permission()) { browse(shelf, offset, limit) }
            }
            override suspend fun search(query: String, online: Boolean): Reply<List<MediaItem>> {
                val required = setOf(if (online) Capability.SEARCH_ONLINE else Capability.LIBRARY_READ)
                denied(required)?.let { return it }
                if (!query.validInput(200)) return Reply.Error(Failure.INVALID_ARGUMENT)
                return mediaQuery(required) { search(query.trim(), online).take(40) }
            }
            override suspend fun send(action: Action): Reply<Unit> = call(*action.permissions().toTypedArray()) {
                when {
                    !action.valid() -> Reply.Error(Failure.INVALID_ARGUMENT)
                    backend == null -> Reply.Error(Failure.NOT_READY)
                    backend?.execute(action) == true -> Reply.Value(Unit)
                    else -> Reply.Error(Failure.REJECTED)
                }
            }
        }

        internal fun start() {
            if (Capability.PLAYER_READ in grants) lifetime.launch {
                controls.playback.collect { synchronized(lock) { if (!revoked.value) state.value = it } }
            }
        }

        val api: VesperSdk = object : VesperSdk {
            override val version = SDK_VERSION
            override val media = mediaApi
            override val player: PlayerApi = controls
            override val queue: QueueApi = queueApi
            override val storage = object : StorageApi {
                override suspend fun read(key: String): Reply<String?> = call(Capability.PACK_STORAGE_READ) {
                    if (!PackStoragePolicy.validKey(key)) Reply.Error(Failure.INVALID_ARGUMENT)
                    else storagePort?.let { Reply.Value(PackStoragePolicy.checked(it.snapshot())[key]) }
                        ?: Reply.Error(Failure.NOT_READY)
                }
                override suspend fun keys(): Reply<List<String>> = call(Capability.PACK_STORAGE_READ) {
                    storagePort?.let { Reply.Value(PackStoragePolicy.checked(it.snapshot()).keys.sorted()) }
                        ?: Reply.Error(Failure.NOT_READY)
                }
                override suspend fun write(key: String, value: String): Reply<Unit> = call(Capability.PACK_STORAGE_WRITE) {
                    if (!PackStoragePolicy.validKey(key) || !PackStoragePolicy.validValue(value))
                        return@call Reply.Error(Failure.INVALID_ARGUMENT)
                    val port = storagePort ?: return@call Reply.Error(Failure.NOT_READY)
                    val next = PackStoragePolicy.checked(port.snapshot()) + (key to value)
                    if (!PackStoragePolicy.valid(next)) Reply.Error(Failure.REJECTED)
                    else if (port.replace(next)) Reply.Value(Unit) else Reply.Error(Failure.REJECTED)
                }
                override suspend fun remove(key: String): Reply<Unit> = call(Capability.PACK_STORAGE_WRITE) {
                    if (!PackStoragePolicy.validKey(key)) return@call Reply.Error(Failure.INVALID_ARGUMENT)
                    val port = storagePort ?: return@call Reply.Error(Failure.NOT_READY)
                    if (port.replace(PackStoragePolicy.checked(port.snapshot()) - key)) Reply.Value(Unit)
                    else Reply.Error(Failure.REJECTED)
                }
            }
            override val host = object : HostUiApi {
                override suspend fun open(surface: HostSurface) = call(*(
                    if (surface.advanced) arrayOf(Capability.HOST_UI, Capability.HOST_ADVANCED_UI)
                    else arrayOf(Capability.HOST_UI))) {
                    if (hostUi(surface)) Reply.Value(Unit) else Reply.Error(Failure.REJECTED)
                }
            }
        }
    }
}
