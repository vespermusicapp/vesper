package `in`.nishantapps.vesper.sandbox

import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import vesper.core.SdkEndpoint
import vesper.sdk.*

internal const val SDK_INSTALL = 20
internal const val SDK_CALL = StandaloneUiProtocol.CALL
internal const val SDK_WATCH = StandaloneUiProtocol.WATCH
internal const val SDK_CANCEL = StandaloneUiProtocol.CANCEL
internal const val SDK_REPLY = StandaloneUiProtocol.REPLY
internal const val SDK_END = StandaloneUiProtocol.END
internal const val SDK_ACK = StandaloneUiProtocol.ACK
internal const val SDK_DOCUMENT = 27
internal const val SDK_DOCUMENT_ACK = 28
internal const val SDK_EVENT = 29
internal const val SDK_CLOSE = StandaloneUiProtocol.CLOSE
internal const val SDK_ENVIRONMENT = 31
internal const val SDK_HOST_EVENT = 32

private const val MAX_CALLS = 8
private const val MAX_WATCHES = 32
private const val CALL_TIMEOUT = 20_000L
private const val ACK_TIMEOUT = 10_000L

internal fun sdkMessage(kind: Int, id: Int = 0, seq: Int = 0, payload: ByteArray? = null,
    operation: String? = null): Message = Message.obtain(null, kind, id, seq).apply {
    data = Bundle().apply {
        payload?.let { putByteArray("payload", it) }
        operation?.let { putString("op", it) }
    }
}

/** Host side; only PackConnection may feed this after checking Messenger.sendingUid. */
internal class HostSdkChannel(
    private val endpoint: SdkEndpoint,
    private val outgoing: (Message) -> Unit,
    private val fail: () -> Unit
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private data class Pending(val watch: Boolean, val job: Job, var seq: Int = 0,
        var ack: CompletableDeferred<Unit>? = null)
    private val pending = mutableMapOf<Int, Pending>()
    private var window = SystemClock.elapsedRealtime()
    private var count = 0
    private var lastId = 0
    private var ended = false
    // Serialize large outbound frames across all requests. Each must be acknowledged.
    private val credit = kotlinx.coroutines.sync.Semaphore(1)

    fun receive(msg: Message) {
        if (ended) return
        val now = SystemClock.elapsedRealtime()
        if (now - window >= 1000) { window = now; count = 0 }
        if (++count > 160) { fail(); return }
        val id = msg.arg1
        when (msg.what) {
            SDK_CANCEL -> pending.remove(id)?.job?.cancel()
            SDK_ACK -> pending[id]?.let { p ->
                if (p.seq == msg.arg2) p.ack?.complete(Unit)
            }
            SDK_CALL, SDK_WATCH -> {
                if (id <= lastId) { fail(); return }
                lastId = id
                val watch = msg.what == SDK_WATCH
                if (pending.values.count { it.watch == watch } >= (if (watch) MAX_WATCHES else MAX_CALLS)) {
                    outgoing(sdkMessage(SDK_END, id, Failure.NOT_READY.ordinal))
                    return
                }
                val op: String
                val bytes: ByteArray
                try {
                    op = requireNotNull(msg.data.getString("op")).also { require(it.length <= 64) }
                    bytes = requireNotNull(msg.data.getByteArray("payload")).also { require(it.size in 1..SdkWire.MAX_REQUEST) }
                } catch (_: Exception) { fail(); return }
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        if (watch) {
                            val request = SdkWire.decodeWatch(op, bytes)
                            endpoint.watch(request).conflate().collect { value ->
                                deliver(id, op, value)
                                delay(250)
                            }
                        } else {
                            val request = SdkWire.decodeCall(op, bytes)
                            val result = withTimeoutOrNull(CALL_TIMEOUT) { endpoint.call(request) }
                                ?: Reply.Error(Failure.NOT_READY)
                            deliver(id, op, result)
                        }
                        outgoing(sdkMessage(SDK_END, id, -1))
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        outgoing(sdkMessage(SDK_END, id, Failure.REJECTED.ordinal))
                    } finally { pending.remove(id) }
                }
                pending[id] = Pending(watch, job)
                job.start()
            }
        }
    }
    private suspend fun deliver(id: Int, op: String, value: Reply<*>) {
        credit.acquire()
        try {
            val p = pending[id] ?: return
            val result = try { SdkWire.encodeReply(op, value) }
            catch (_: Exception) { SdkWire.encodeReply(op, Reply.Error(Failure.REJECTED)) }
            val ack = CompletableDeferred<Unit>()
            p.ack = ack
            outgoing(sdkMessage(SDK_REPLY, id, ++p.seq, result))
            if (withTimeoutOrNull(ACK_TIMEOUT) { ack.await() } == null) {
                fail()
                throw CancellationException("SDK acknowledgment timed out")
            }
            p.ack = null
        } finally { credit.release() }
    }
    override fun close() {
        ended = true
        scope.cancel()
        pending.clear()
    }
}

/** Worker side. Scope confines mutable routing state to its service main dispatcher. */
internal class WorkerSdkTransport(
    override val version: Int,
    granted: Set<Capability>,
    private val outgoing: (Message) -> Unit
) : SdkTransport {
    override val grants = MutableStateFlow(granted.toSet())
    override val closed = MutableStateFlow(false)
    private data class Item(val bytes: ByteArray?, val error: Failure? = null, val seq: Int = 0)
    private val pending = mutableMapOf<Int, Channel<Item>>()
    private var nextId = 0
    private fun open(request: Any, watch: Boolean): Pair<Int, Channel<Item>> {
        check(!closed.value)
        check(nextId < Int.MAX_VALUE)
        val packet = SdkWire.encodeRequest(request)
        val id = ++nextId
        val channel = Channel<Item>(1)
        pending[id] = channel
        try {
            outgoing(sdkMessage(if (watch) SDK_WATCH else SDK_CALL, id,
                payload = packet.bytes, operation = packet.operation))
        } catch (error: Exception) {
            pending.remove(id)
            channel.close()
            throw error
        }
        return id to channel
    }

    private fun remove(id: Int) {
        pending.remove(id)?.close()
        if (!closed.value) runCatching { outgoing(sdkMessage(SDK_CANCEL, id)) }
    }
    fun receive(msg: Message) {
        if (closed.value) return
        val id = msg.arg1
        val channel = pending[id]
        when (msg.what) {
            SDK_REPLY -> {
                val bytes = msg.data.getByteArray("payload")
                if (bytes == null || bytes.size !in 1..SdkWire.MAX_RESULT) { close(); return }
                if (channel != null && channel.trySend(Item(bytes, seq = msg.arg2)).isFailure) { close(); return }
                if (channel == null) outgoing(sdkMessage(SDK_ACK, id, msg.arg2))
            }
            SDK_END -> {
                val error = Failure.entries.getOrNull(msg.arg2)
                if (error != null) channel?.trySend(Item(null, error))
                channel?.close()
            }
            SDK_CLOSE -> close()
        }
    }

    override suspend fun <T> call(request: SdkCall<T>): Reply<T> = withContext(Dispatchers.Main.immediate) {
        if (closed.value) return@withContext Reply.Error(Failure.CLOSED)
        val (id, channel) = try { open(request, false) }
        catch (_: Exception) { return@withContext Reply.Error(Failure.REJECTED) }
        try {
            val item = withTimeoutOrNull(CALL_TIMEOUT + ACK_TIMEOUT) { channel.receiveCatching().getOrNull() }
            if (item?.bytes != null) {
                outgoing(sdkMessage(SDK_ACK, id, item.seq))
                SdkWire.decodeReply<T>(request, item.bytes)
            }
            else Reply.Error(item?.error ?: if (closed.value) Failure.CLOSED else Failure.NOT_READY)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { Reply.Error(Failure.REJECTED) }
        finally { remove(id) }
    }

    override fun <T> watch(request: SdkWatch<T>): Flow<Reply<T>> = flow {
        if (closed.value) { emit(Reply.Error(Failure.CLOSED)); return@flow }
        val (id, channel) = try { open(request, true) }
        catch (_: Exception) { emit(Reply.Error(Failure.REJECTED)); return@flow }
        try {
            for (item in channel) {
                val reply = if (item.bytes != null) try { SdkWire.decodeReply<T>(request, item.bytes) }
                    catch (_: Exception) { Reply.Error(Failure.REJECTED) }
                else Reply.Error(item.error ?: Failure.REJECTED)
                emit(reply)
                if (item.bytes != null) outgoing(sdkMessage(SDK_ACK, id, item.seq))
                if (reply is Reply.Error) break
            }
        } finally { remove(id) }
        if (closed.value) emit(Reply.Error(Failure.CLOSED))
    }.flowOn(Dispatchers.Main.immediate).buffer(0)

    override fun close() {
        // TransportSdk and extension code may call close from a non-main coroutine.
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { close() }
            return
        }
        if (closed.value) return
        closed.value = true
        runCatching { outgoing(sdkMessage(SDK_CLOSE)) }
        grants.value = emptySet()
        pending.values.forEach { it.close() }
        pending.clear()
    }
}
