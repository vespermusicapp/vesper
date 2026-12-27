package `in`.nishantapps.vesper.playback.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import java.io.Closeable
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors

internal data class AudioRange(val start: Long, val end: Long)

/** Supports the single byte range used by Cast receivers for seeking. */
internal fun castRange(value: String?, length: Long): AudioRange? {
    if (length <= 0) return null
    if (value == null) return AudioRange(0, length - 1)
    val match = Regex("bytes=(\\d*)-(\\d*)").matchEntire(value.trim()) ?: return null
    val (first, last) = match.destructured
    if (first.isEmpty()) {
        val suffix = last.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return AudioRange((length - suffix).coerceAtLeast(0), length - 1)
    }
    val start = first.toLongOrNull()?.takeIf { it in 0 until length } ?: return null
    val end = if (last.isEmpty()) length - 1 else last.toLongOrNull()?.coerceAtMost(length - 1) ?: return null
    return if (end >= start) AudioRange(start, end) else null
}

/** One explicitly selected MediaStore audio file, on Wi-Fi only. No streaming proxy. */
internal class LocalCastSource private constructor(
    private val context: Context,
    private val uri: Uri,
    val mime: String,
    private val length: Long,
    private val server: ServerSocket
) : Closeable {
    private val token = "/audio/${UUID.randomUUID()}"
    val url = "http://${server.inetAddress.hostAddress}:${server.localPort}$token"
    private val clients = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    private val workers = Executors.newFixedThreadPool(2)
    @Volatile private var closed = false

    init {
        Thread({
            while (!closed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                if (closed || clients.size >= 4) { runCatching { socket.close() }; continue }
                clients.add(socket)
                try {
                    workers.execute {
                        try { socket.use { serve(it) } } catch (_: Exception) { }
                        finally { clients.remove(socket) }
                    }
                } catch (_: Exception) { clients.remove(socket); socket.close() }
            }
        }, "vesper-cast-source").apply { isDaemon = true; start() }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 8_000
        val input = socket.getInputStream().buffered()
        fun line(): String {
            val result = StringBuilder()
            while (result.length < 4096) {
                val byte = input.read()
                if (byte < 0 || byte == 10) return result.toString().trimEnd('\r')
                result.append(byte.toChar())
            }
            error("request too long")
        }
        val request = line().split(' ')
        var range: String? = null
        var complete = false
        repeat(48) {
            if (!complete) {
                val header = line()
                if (header.isEmpty()) complete = true
                else if (header.startsWith("Range:", true)) range = header.substringAfter(':').trim()
            }
        }
        if (!complete) return
        val output = socket.getOutputStream().buffered()
        fun respond(status: String, headers: String = "") {
            output.write(("HTTP/1.1 $status\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Expose-Headers: Content-Range, Accept-Ranges, Content-Length\r\n$headers\r\n").toByteArray(Charsets.US_ASCII))
            output.flush()
        }
        val method = request.getOrNull(0)
        if (request.getOrNull(1) != token || method !in listOf("GET", "HEAD", "OPTIONS")) {
            respond("404 Not Found", "Content-Length: 0\r\n"); return
        }
        if (method == "OPTIONS") {
            respond("204 No Content", "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nAccess-Control-Allow-Headers: Range\r\nContent-Length: 0\r\n")
            return
        }
        val part = castRange(range, length)
        if (part == null) {
            respond("416 Range Not Satisfiable", "Content-Range: bytes */$length\r\nContent-Length: 0\r\n"); return
        }
        val count = part.end - part.start + 1
        val rangeHeader = if (range == null) "" else "Content-Range: bytes ${part.start}-${part.end}/$length\r\n"
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { asset ->
            // Duplicate the descriptor so the stream and asset have independent ownership.
            val dup = android.os.ParcelFileDescriptor.dup(asset.fileDescriptor)
            android.os.ParcelFileDescriptor.AutoCloseInputStream(dup).use { file ->
                file.channel.position(asset.startOffset + part.start)
                respond(if (range == null) "200 OK" else "206 Partial Content",
                    "Content-Type: $mime\r\nAccept-Ranges: bytes\r\nContent-Length: $count\r\n$rangeHeader")
                if (method == "HEAD") return
                var remaining = count
                val buffer = ByteArray(32 * 1024)
                while (!closed && remaining > 0) {
                    val read = file.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                    if (read < 0) break
                    if (read == 0) continue
                    output.write(buffer, 0, read)
                    remaining -= read
                }
                output.flush()
            }
        }
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        clients.forEach { runCatching { it.close() } }
        workers.shutdownNow()
    }

    companion object {
        fun open(context: Context, uri: Uri): LocalCastSource {
            require(uri.scheme == "content" && uri.authority == "media" &&
                uri.pathSegments.contains("audio")) { "not a device audio file" }
            val mime = context.contentResolver.getType(uri)?.lowercase()
                ?.takeIf { it in setOf("audio/mpeg", "audio/mp4", "audio/aac", "audio/flac", "audio/ogg", "audio/wav", "audio/x-wav", "audio/x-flac", "audio/webm", "audio/opus") }
                ?: error("unsupported audio type")
            val length = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                ?.takeIf { it > 0 } ?: error("unknown audio size")
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val address = manager.allNetworks.asSequence()
                .filter { manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
                .flatMap { manager.getLinkProperties(it)?.linkAddresses.orEmpty().asSequence() }
                .map { it.address }.filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress } ?: error("Wi-Fi required")
            return LocalCastSource(context, uri, mime, length, ServerSocket(0, 4, address))
        }
    }
}
