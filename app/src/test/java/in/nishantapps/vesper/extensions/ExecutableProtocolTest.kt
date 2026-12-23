package `in`.nishantapps.vesper.extensions

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExecutableProtocolTest {
    private val meta = """{"apiVersion":2,"id":"test.player","name":"Player","version":"1","screens":["player"],"permissions":["playback.read"]}"""
    private fun zip(entries: Map<String,String>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { stream ->
            entries.forEach { (name,content) ->
                stream.putNextEntry(ZipEntry(name));stream.write(content.toByteArray());stream.closeEntry()
            }
        }
    }.toByteArray()

    @Test fun packageValidation() {
        val result=ExecutableCodec.unpack(zip(mapOf("manifest.json" to meta,"bundle.js" to "'ok'")).inputStream())
        assertEquals("test.player",result.manifest.id)
        assertFalse(result.enabled)
        val restored=ExecutableCodec.decode(ExecutableCodec.encode(listOf(result)))
        assertEquals(listOf(result),restored)
        assertTrue(runCatching { ExecutableCodec.unpack(zip(mapOf("manifest.json" to meta,"../bundle.js" to "'ok'")).inputStream()) }.isFailure)
        assertTrue(runCatching { ExecutableCodec.manifest(meta.replace("playback.read","accounts.read")) }.isFailure)
        assertTrue(runCatching { ExecutableCodec.unpack(zip(mapOf("manifest.json" to meta,"bundle.js" to "x".repeat(ExtensionRuntime.MAX_SCRIPT_BYTES+1))).inputStream()) }.isFailure)
    }

    @Test fun rejectsUnsafeFrames() {
        val root="""{"type":"button","text":"Play","event":"e.0"}"""
        val frame="""{"root":$root,"commands":[{"action":"playback.toggle"}]}"""
        assertTrue(runCatching { ExecutableProtocol.parse(frame,false) }.isFailure)
        assertEquals("playback.toggle",ExecutableProtocol.parse(frame,true).commands.single().action)
        assertTrue(runCatching { ExecutableProtocol.parse("""{"root":{"type":"webview"}}""",false) }.isFailure)
        assertTrue(runCatching { ExecutableProtocol.parse("""{"root":{"type":"row","children":[$root,$root]}}""",false) }.isFailure)
        val nodes=(1..61).joinToString(","){"""{"type":"text","text":"x"}"""}
        assertTrue(runCatching { ExecutableProtocol.parse("""{"root":{"type":"column","children":[$nodes]}}""",false) }.isFailure)
    }
}
