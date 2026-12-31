package `in`.nishantapps.vesper.sandbox

import android.content.*
import android.os.*
import vesper.pack.Layout
import vesper.pack.PackState
import vesper.sdk.*
import vesper.sdk.ui.*
import vesper.sdk.render.PackVisualAssets
import vesper.sdk.render.SdkRendererProfile
import vesper.core.SdkEndpoint
import vesper.core.UiValidation
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

private fun decodeLayout(b: Bundle): Layout? {
    val rows = b.getStringArrayList("rows").orEmpty()
    val tabs = b.getStringArrayList("tabs").orEmpty()
    val home = b.getStringArrayList("home").orEmpty()
    val library = b.getStringArrayList("library").orEmpty()
    fun List<String>.matches(vararg keys: String) = size == keys.size && containsAll(keys.toList())
    if (!tabs.matches("Home","Search","Player","Lyrics","Library") ||
        !home.matches("Recent","Mixes","Discover") ||
        !library.matches("Liked","Playlists","Downloads","Device") ||
        !(rows.matches("title","artist","artwork","timeline","transport","actions") ||
          rows.matches("title","artist","vinyl","timeline","transport","actions"))) {
        return null
    }
    val trees = try {
        vesper.pack.TreeCodec.decode(b.getIntArray("playerTree"), true) to
            vesper.pack.TreeCodec.decode(b.getIntArray("pageTree"), false)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val layout = Layout(b.getInt("bg") or 0xFF000000.toInt(),
        b.getInt("fg") or 0xFF000000.toInt(), b.getInt("accent") or 0xFF000000.toInt(),
        b.getInt("size").coerceIn(18,48), b.getBoolean("center"), rows,
        tabs, home, library, b.getInt("columns").coerceIn(1,2),
        b.getInt("corner").coerceIn(0,32), b.getInt("transition").coerceIn(0,600),
        b.getInt("rotation").let { if (it == 0) 0 else it.coerceIn(6000,60000) }, trees.first, trees.second)
    return layout
}

/** One binding per activation. Dropped callbacks cannot update the next pack. */
internal class PackConnection(
    private val context: Context,
    private val name: String,
    private val archive: ByteArray,
    private val session: vesper.core.SessionHost.Session,
    private val onFrame: (NowPlaying) -> Unit,
    private val onError: () -> Unit,
    private val environment: UiEnvironment = UiEnvironment(360, 640, true, "en", false),
    private val onDocument: (UiDocument) -> Unit = {},
    val assets: PackVisualAssets = PackVisualAssets.EMPTY
) : ServiceConnection, AutoCloseable {
    private var bound = false
    private var workerUid = -1
    private var remote: Messenger? = null
    private val sdkMode = name in sdkUiPacks
    private var channel: HostSdkChannel? = null
    private var document: UiDocument? = null
    private var documentSequence = 0
    private var currentEnvironment = environment
    private var lastSentEnvironment: UiEnvironment? = null
    private var lastDocumentAt = 0L
    val sdk get() = session.api
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var state = PackState(false, false, false, false)
    val player get() = session.api.player
    private val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (!bound) return@Handler true
        if (msg.what != PROBE && (workerUid <= 0 || msg.sendingUid != workerUid)) return@Handler true
        when (msg.what) {
            PROBE -> {
                if (workerUid != -1 || msg.sendingUid != msg.arg1 || msg.arg1 <= 0 ||
                    Process.isApplicationUid(msg.arg1)) {
                    fail()
                } else {
                    workerUid = msg.arg1
                    if (sdkMode) {
                        channel = HostSdkChannel(SdkEndpoint(session.api), ::sendSdkMessage, ::fail)
                        send(SDK_INSTALL)
                    } else send(INSTALL)
                }
            }
            SDK_CALL, SDK_WATCH, SDK_CANCEL, SDK_ACK -> if (sdkMode) channel?.receive(msg)
            SDK_CLOSE -> if (sdkMode) fail()
            SDK_DOCUMENT -> {
                if (!sdkMode) return@Handler true
                val next = runCatching {
                    require(msg.arg1 == documentSequence + 1)
                    val time = SystemClock.elapsedRealtime()
                    require(lastDocumentAt == 0L || time - lastDocumentAt >= 50L)
                    lastDocumentAt = time
                    SdkWire.decodeDocument(requireNotNull(msg.data.getByteArray("payload"))).also {
                        require(UiValidation.valid(it) && SdkRendererProfile.supports(it, assets, session.api.media.grants))
                        require(document?.let { old -> it.revision > old.revision } != false)
                    }
                }.getOrNull()
                if (next == null) fail() else {
                    document = next
                    documentSequence = msg.arg1
                    onDocument(next)
                    sendSdkMessage(sdkMessage(SDK_DOCUMENT_ACK, documentSequence))
                }
            }
            FRAME -> {
                if (sdkMode) return@Handler true
                if (workerUid <= 0 || msg.sendingUid != workerUid) return@Handler true
                val layout = runCatching {
                    require(msg.data.getString("name") == name)
                    decodeLayout(msg.data)
                }.getOrNull()
                if (layout == null) fail() else onFrame(NowPlaying(name, layout))
            }
            FAILED -> fail()
        }
        true
    })

    fun start() {
        bound = runCatching {
            context.bindService(Intent(context, UiWorker::class.java), this, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) {
            close()
            onError()
            return
        }
        if (!sdkMode) scope.launch {
            val media = session.api.media
            media.nowPlaying.combine(media.downloads) { playback, counts ->
                val current = (playback as? Reply.Value)?.data
                PackState(current?.playing == true, current?.song != null, current?.buffering == true,
                    current?.ready == true, (counts as? Reply.Value)?.data?.active?.coerceIn(0, 10000))
            }.distinctUntilChanged().collect {
                state = it
                if (workerUid > 0) send(UPDATE)
            }
        }
    }

    private fun send(kind: Int) {
        val message = Message.obtain(null, kind, if (state.playing) 1 else 0, if (state.hasTrack) 1 else 0)
        message.replyTo = reply
        message.data = Bundle().apply {
            putString("name", name)
            putInt("sdk", session.api.version)
            putBoolean("buffering", state.buffering)
            putBoolean("ready", state.ready)
            state.activeDownloads?.let { putInt("downloads", it) }
            if (kind == INSTALL) putByteArray("archive", archive)
            if (kind == SDK_INSTALL) {
                putInt("wire", SdkWire.VERSION)
                putStringArrayList("grants", ArrayList(session.api.media.grants.map { it.name }))
                putByteArray("environment", SdkWire.encodeEnvironment(currentEnvironment))
                lastSentEnvironment = currentEnvironment
            }
        }
        if (kind == SDK_INSTALL) {
            // Transfer a read-only descriptor for this exact catalog archive, not a filesystem
            // path or a large Binder byte array. Worker re-verifies the full digest.
            try {
                ParcelFileDescriptor.open(packFile(context, name), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    message.data.putParcelable("packArchive", fd)
                    sendSdkMessage(message)
                }
            } catch (_: Exception) { fail() }
        } else sendSdkMessage(message)
    }

    fun updateEnvironment(value: UiEnvironment) {
        if (!sdkMode || !UiValidation.validEnvironment(value)) return
        currentEnvironment = value
        if (!bound || workerUid <= 0 || value == lastSentEnvironment) return
        lastSentEnvironment = value
        sendSdkMessage(sdkMessage(SDK_ENVIRONMENT, payload = SdkWire.encodeEnvironment(value)))
    }
    fun openPlayer() {
        if (bound && sdkMode && workerUid > 0)
            sendSdkMessage(sdkMessage(SDK_HOST_EVENT, payload = SdkWire.encodeHostEvent(UiHostEvent.OPEN_PLAYER)))
    }

    private fun sendSdkMessage(message: Message) {
        if (!bound) return
        try { requireNotNull(remote).send(message) }
        catch (_: Exception) { fail() }
    }
    fun event(event: UiEvent) {
        if (!bound || !sdkMode || document?.let { UiValidation.validEvent(it, event) } != true) return
        val bytes = runCatching { SdkWire.encodeEvent(event) }.getOrNull() ?: return
        sendSdkMessage(sdkMessage(SDK_EVENT, payload = bytes))
    }

    override fun onServiceConnected(component: ComponentName, service: IBinder) {
        if (!bound) return
        remote = Messenger(service)
        send(PROBE)
    }
    override fun onServiceDisconnected(component: ComponentName) = fail()
    override fun onBindingDied(component: ComponentName) = fail()
    override fun onNullBinding(component: ComponentName) = fail()
    private fun fail() {
        if (!bound) return
        close()
        onError()
    }
    override fun close() {
        if (bound && sdkMode) runCatching { remote?.send(sdkMessage(SDK_CLOSE)) }
        channel?.close()
        channel = null
        document = null
        scope.cancel()
        session.close()
        assets.close()
        if (bound) context.unbindService(this)
        bound = false
        workerUid = -1
        remote = null
    }
}
