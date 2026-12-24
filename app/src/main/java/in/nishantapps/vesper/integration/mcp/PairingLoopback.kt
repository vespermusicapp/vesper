package `in`.nishantapps.vesper.integration.mcp

import org.json.JSONObject
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Locale
import kotlin.concurrent.thread

/** A pairing-only HTTP endpoint. No playback, keys, credentials, or device identity are exposed here. */
internal class PairingLoopback(
    private val port: Int = 8763,
    private val receive: (String) -> Unit
) : AutoCloseable {
    private var listener: ServerSocket? = null
    @Synchronized fun start(): Int {
        listener?.takeIf { !it.isClosed }?.let { return it.localPort }
        val server = ServerSocket()
        try {
            server.reuseAddress = true
            server.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 4)
        } catch (failure: Exception) {
            server.close()
            throw failure
        }
        listener = server
        thread(name = "vesper-pairing-loopback", isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: SocketException) { break }
                    catch (_: Exception) { if (server.isClosed) break else continue }
                socket.use { runCatching { serve(it, server.localPort) } }
            }
        }
        return server.localPort
    }
    @Synchronized override fun close() {
        listener?.close()
        listener = null
    }
    private fun serve(socket: Socket, boundPort: Int) {
        socket.soTimeout = 1500
        if (!socket.inetAddress.isLoopbackAddress) return
        val deadline = System.nanoTime() + 3_000_000_000L
        val input = BufferedInputStream(socket.getInputStream())
        var remainingHeaderBytes = 8192
        fun line(): String {
            val bytes = java.io.ByteArrayOutputStream()
            while (remainingHeaderBytes-- > 0) {
                require(System.nanoTime() < deadline)
                val c = input.read()
                require(c >= 0)
                if (c == 13) {
                    require(input.read() == 10)
                    remainingHeaderBytes--
                    return bytes.toString("US-ASCII")
                }
                require(c == 9 || c in 32..126)
                bytes.write(c)
            }
            error("Oversized headers")
        }
        val request = line()
        val headers = mutableMapOf<String, String>()
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            val colon = header.indexOf(':')
            require(colon > 0)
            val key = header.substring(0, colon).lowercase(Locale.ROOT)
            require(key.matches(Regex("[a-z0-9-]+")) && key !in headers)
            headers[key] = header.substring(colon + 1).trim()
        }
        val allowed = headers["origin"] == PAIRING_ORIGIN &&
            headers["host"] == "127.0.0.1:$boundPort" && "transfer-encoding" !in headers
        fun reply(status: String, cors: Boolean = allowed) {
            val response = buildString {
                append("HTTP/1.1 $status\r\nConnection: close\r\nContent-Length: 0\r\nCache-Control: no-store\r\n")
                append("X-Content-Type-Options: nosniff\r\n")
                if (cors) append("Access-Control-Allow-Origin: $PAIRING_ORIGIN\r\nVary: Origin\r\n")
                if (cors && request.startsWith("OPTIONS ")) append("Access-Control-Allow-Methods: POST\r\nAccess-Control-Allow-Headers: Content-Type\r\n")
                append("\r\n")
            }
            socket.getOutputStream().apply { write(response.toByteArray(Charsets.US_ASCII)); flush() }
        }
        if (!allowed) { reply("403 Forbidden", false); return }
        if (request == "OPTIONS /pair HTTP/1.1") {
            val requested = headers["access-control-request-headers"].orEmpty().lowercase(Locale.ROOT)
                .split(',').map(String::trim).filter(String::isNotEmpty)
            if (headers["access-control-request-method"] == "POST" && requested.all { it == "content-type" })
                reply("204 No Content")
            else reply("400 Bad Request")
            return
        }
        if (request != "POST /pair HTTP/1.1") { reply("404 Not Found"); return }
        val length = headers["content-length"]?.toIntOrNull()
        if (headers["content-type"]?.substringBefore(';')?.trim() != "application/json" || length == null || length !in 1..512) {
            reply("400 Bad Request"); return
        }
        val body = ByteArray(length)
        var offset = 0
        while (offset < body.size) {
            require(System.nanoTime() < deadline)
            val read = input.read(body, offset, body.size - offset)
            require(read > 0)
            offset += read
        }
        val challenge = runCatching {
            val json = JSONObject(String(body, Charsets.UTF_8))
            require(json.length() == 1)
            json.getString("challenge").takeIf(pairingToken::matches)
        }.getOrNull()
        if (challenge == null) { reply("400 Bad Request"); return }
        receive(challenge)
        reply("202 Accepted")
    }
}
