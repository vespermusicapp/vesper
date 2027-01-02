package `in`.nishantapps.vesper.sandbox

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import vesper.sdk.*
import vesper.sdk.ui.*
import vesper.core.UiValidation

internal const val PROBE = 1
internal const val UPDATE = 3
internal const val FAILED = 5
internal const val FRAME = 6

internal const val INSTALL = 7

class UiWorker : Service() {
    private var pack: vesper.pack.PlayerPack? = null
    private var active = ""
    private var ownerUid = -1
    private var owner: Messenger? = null
    private var modern: WorkerUiRuntime? = null
    private val endpoint = Messenger(Handler(Looper.getMainLooper()) { request ->
        val client = request.replyTo ?: owner ?: return@Handler true
        if (request.what == PROBE && ownerUid == -1) {
            if (!Process.isApplicationUid(request.sendingUid) || request.replyTo == null) return@Handler true
            ownerUid = request.sendingUid
            owner = client
        }
        if (request.sendingUid != ownerUid || client.binder != owner?.binder) return@Handler true
        try {
            check(!Process.isApplicationUid(Process.myUid()))
            if (Build.VERSION.SDK_INT >= 28) check(Process.isIsolated())
            check(checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_DENIED)
            when (request.what) {
                PROBE -> client.send(Message.obtain(null, PROBE, Process.myUid(), 0))
                SDK_INSTALL -> {
                    check(modern == null && pack == null)
                    val name = requireNotNull(request.data.getString("name"))
                    require(name in sdkUiPacks && name in catalog)
                    require(request.data.getInt("wire") == SdkWire.VERSION)
                    require(request.data.getInt("sdk") == SDK_VERSION)
                    val environment = SdkWire.decodeEnvironment(requireNotNull(request.data.getByteArray("environment")))
                    require(UiValidation.validEnvironment(environment))
                    val grants = requireNotNull(request.data.getStringArrayList("grants")).map(Capability::valueOf).toSet()
                    @Suppress("DEPRECATION")
                    val fd = requireNotNull(request.data.getParcelable<ParcelFileDescriptor>("packArchive"))
                    val dex = ParcelFileDescriptor.AutoCloseInputStream(fd).use {
                        verifiedDex(name, readSdkArchive(it))
                    }
                    val loader = dalvik.system.InMemoryDexClassLoader(java.nio.ByteBuffer.wrap(dex), javaClass.classLoader)
                    val type = loader.loadClass("vesper.plugin.Entry")
                    check(type.classLoader === loader)
                    val extension = type.getDeclaredConstructor().newInstance() as UiExtension
                    require(extension.minimumSdk in 1..SDK_VERSION && extension.uiVersion == UI_SDK_VERSION)
                    modern = WorkerUiRuntime(extension, environment, grants, client).also { it.start() }
                }
                SDK_REPLY, SDK_END, SDK_DOCUMENT_ACK, SDK_EVENT, SDK_ENVIRONMENT, SDK_HOST_EVENT, SDK_CLOSE -> modern?.receive(request)
                INSTALL, UPDATE -> {
                    check(modern == null)
                    val name = request.data.getString("name") ?: return@Handler true
                    require(name in catalog && name !in sdkUiPacks && name != NATIVE_ORIGINAL)
                    val candidate = if (request.what == INSTALL) {
                        val dex = verifiedDex(name, checkNotNull(request.data.getByteArray("archive")))
                        val loader = dalvik.system.InMemoryDexClassLoader(
                            java.nio.ByteBuffer.wrap(dex), javaClass.classLoader)
                        val type = loader.loadClass("vesper.plugin.Entry")
                        check(type.classLoader === loader)
                        type.getDeclaredConstructor().newInstance() as vesper.pack.PlayerPack
                    } else {
                        if (active != name) return@Handler true
                        checkNotNull(pack)
                    }
                    val layout = if (candidate is vesper.pack.ReactivePack) {
                        require(candidate.minimumSdk in 1..request.data.getInt("sdk"))
                        candidate.layout(vesper.pack.PackState(
                            request.arg1 == 1, request.arg2 == 1,
                            request.data.getBoolean("buffering"), request.data.getBoolean("ready"),
                            request.data.getInt("downloads", -1).takeIf { it in 0..10000 }
                        ))
                    } else candidate.layout(request.arg1 == 1, request.arg2 == 1)
                    val result = Bundle().apply {
                        putString("name", name)
                        putIntArray("playerTree", vesper.pack.TreeCodec.encode(layout.player))
                        putIntArray("pageTree", vesper.pack.TreeCodec.encode(layout.pages))
                        putInt("bg", layout.background)
                        putInt("fg", layout.foreground)
                        putInt("accent", layout.accent)
                        putInt("size", layout.titleSp)
                        putBoolean("center", layout.centered)
                        putStringArrayList("tabs", ArrayList(layout.tabs))
                        putStringArrayList("home", ArrayList(layout.home))
                        putStringArrayList("library", ArrayList(layout.library))
                        putInt("columns", layout.columns)
                        putInt("corner", layout.cornerDp)
                        putInt("transition", layout.transitionMs)
                        putInt("rotation", layout.rotationMs)
                        putStringArrayList("rows", ArrayList(layout.rows))
                    }
                    pack = candidate
                    active = name
                    client.send(Message.obtain(null, FRAME).apply { data = result })
                }
            }
        } catch (_: RemoteException) {
            // Host closed.
        } catch (error: Throwable) {
            modern?.close()
            modern = null
            android.util.Log.e("UiWorker", "Pack rejected", error)
            runCatching { client.send(Message.obtain(null, FAILED)) }
        }
        true
    })

    override fun onBind(intent: Intent) = endpoint.binder
    override fun onDestroy() {
        modern?.close()
        modern = null
        pack = null
        super.onDestroy()
    }
}

/** Only instantiated for a verified, explicitly registered new-ABI pack. */
private class WorkerUiRuntime(
    private val extension: UiExtension,
    private val environment: UiEnvironment,
    grants: Set<Capability>,
    private val host: Messenger
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private sealed interface Input {
        data class Event(val event: UiEvent) : Input
        data class Environment(val environment: UiEnvironment) : Input
        data class Host(val event: UiHostEvent) : Input
    }
    private val events = kotlinx.coroutines.channels.Channel<Input>(16)
    private val transport = WorkerSdkTransport(SDK_VERSION, grants, host::send)
    private val sdk = TransportSdk(transport, scope)
    private var current: UiDocument? = null
    private var sequence = 0
    private var ack: CompletableDeferred<Unit>? = null
    private var closed = false

    fun start() {
        scope.launch {
            try {
                withTimeout(10_000) { extension.start(sdk, environment) }
                coroutineScope {
                    launch {
                        extension.document.collect { document ->
                            require(UiValidation.valid(document))
                            require(current?.let { document.revision > it.revision } != false)
                            val bytes = SdkWire.encodeDocument(document)
                            val nextAck = CompletableDeferred<Unit>()
                            ack = nextAck
                            current = document
                            host.send(sdkMessage(SDK_DOCUMENT, ++sequence, payload = bytes))
                            check(withTimeoutOrNull(10_000) { nextAck.await() } != null) { "Document acknowledgment timed out" }
                            ack = null
                            // The host enforces a 50 ms minimum between accepted documents.
                            delay(52)
                        }
                    }
                    launch {
                        for (input in events) {
                            check(withTimeoutOrNull(5000) {
                                when (input) {
                                    is Input.Event -> if (current?.let { UiValidation.validEvent(it, input.event) } == true)
                                        extension.event(input.event) else Unit
                                    is Input.Environment -> extension.environmentChanged(input.environment)
                                    is Input.Host -> extension.hostEvent(input.event)
                                }
                            } != null) { "UI event timed out" }
                        }
                    }
                    launch { transport.closed.filter { it }.first(); close() }
                }
            } catch (cancel: CancellationException) {
                if (cancel is TimeoutCancellationException) reject()
                else throw cancel
            } catch (_: Exception) { reject() }
        }
    }

    fun receive(message: Message) {
        if (closed) return
        when (message.what) {
            SDK_DOCUMENT_ACK -> if (message.arg1 == sequence) ack?.complete(Unit)
            SDK_EVENT -> {
                val event = SdkWire.decodeEvent(requireNotNull(message.data.getByteArray("payload")))
                if (current?.let { UiValidation.validEvent(it, event) } == true) {
                    if (events.trySend(Input.Event(event)).isFailure) reject()
                }
            }
            SDK_ENVIRONMENT -> {
                val next = SdkWire.decodeEnvironment(requireNotNull(message.data.getByteArray("payload")))
                require(UiValidation.validEnvironment(next))
                if (events.trySend(Input.Environment(next)).isFailure) reject()
            }
            SDK_HOST_EVENT -> {
                val event = SdkWire.decodeHostEvent(requireNotNull(message.data.getByteArray("payload")))
                if (events.trySend(Input.Host(event)).isFailure) reject()
            }
            SDK_CLOSE -> close()
            else -> transport.receive(message)
        }
    }

    private fun reject() {
        runCatching { host.send(Message.obtain(null, FAILED)) }
        close()
    }

    override fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        events.close()
        sdk.close()
        runCatching { extension.close() }
    }
}
