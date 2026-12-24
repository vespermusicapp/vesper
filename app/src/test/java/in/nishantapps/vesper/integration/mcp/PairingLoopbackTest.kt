package `in`.nishantapps.vesper.integration.mcp

import org.junit.Assert.*
import org.junit.Test
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class PairingLoopbackTest {
    private val token = "A".repeat(43)
    @Test fun exactOriginAndPostRequired() {
        val received = LinkedBlockingQueue<String>()
        PairingLoopback(0) { received.offer(it) }.use { server ->
            val port = server.start()
            fun call(method: String, origin: String, body: String = "", host: String = "127.0.0.1:$port"): String {
                return Socket("127.0.0.1", port).use { socket ->
                    socket.soTimeout = 4000
                    val request = "$method /pair HTTP/1.1\r\nHost: $host\r\nOrigin: $origin\r\n" +
                        "Content-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n" +
                        (if (method == "OPTIONS") "Access-Control-Request-Method: POST\r\nAccess-Control-Request-Headers: content-type\r\n" else "") +
                        "\r\n$body"
                    socket.getOutputStream().apply { write(request.toByteArray()); flush() }
                    socket.getInputStream().bufferedReader().readText()
                }
            }
            val body = """{"challenge":"$token"}"""
            assertTrue(call("OPTIONS", PAIRING_ORIGIN).startsWith("HTTP/1.1 204"))
            val accepted = call("POST", PAIRING_ORIGIN, body)
            assertTrue(accepted.startsWith("HTTP/1.1 202"))
            assertTrue(accepted.contains("Access-Control-Allow-Origin: $PAIRING_ORIGIN"))
            assertEquals(token, received.poll(1, TimeUnit.SECONDS))
            assertTrue(call("POST", "https://evil.example", body).startsWith("HTTP/1.1 403"))
            assertTrue(call("POST", PAIRING_ORIGIN, body, "evil.example").startsWith("HTTP/1.1 403"))
            assertTrue(call("GET", PAIRING_ORIGIN, body).startsWith("HTTP/1.1 404"))
            assertTrue(call("POST", PAIRING_ORIGIN, """{"challenge":"bad"}""").startsWith("HTTP/1.1 400"))
            assertNull(received.poll())
        }
    }
    @Test fun pairingSignaturePayloadIsDomainSeparated() {
        val id = "B".repeat(43)
        assertEquals("vesper-pairing-v1\n$PAIRING_ORIGIN\n$token\n$id", String(pairingMessage(token,id)))
        assertEquals(8,pairingCode(token).length)
        assertNotEquals(pairingCode(token), pairingCode(id))
    }
}
