package `in`.nishantapps.vesper.extensions

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UiPackCodecTest {
    private fun archive(permissions: String, screen: String, extra: Pair<String, String>? = null): ByteArray {
        val manifest = """
            {"apiVersion":1,"id":"example.studio","name":"Studio","version":"1",
             "permissions":$permissions,"screens":{"home":{"type":"column","children":$screen}}}
        """.trimIndent()
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in listOfNotNull("manifest.json" to manifest, extra)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test fun supportsNativeDataRowsWithExplicitPermissions() {
        val rows = """[{"type":"list","source":"downloads","row":{"type":"button","label":{"bind":"title"},"action":"play"}}]"""
        val pack = UiPackCodec.decode(archive("""["downloads","playback"]""", rows))
        assertEquals(setOf("downloads", "playback"), pack.permissions)
        val list = pack.screens.getValue(UiRoute.HOME).children.single() as UiNode.ListRows
        assertEquals(UiSource.DOWNLOADS, list.source)
        assertEquals(UiAction.PLAY, (list.row as UiNode.Button).action)
    }

    @Test fun rejectsAccessWithoutItsDeclaredPermission() {
        assertThrows(IllegalArgumentException::class.java) {
            UiPackCodec.decode(archive("[]",
                """[{"type":"text","value":{"bind":"playbackTitle"}}]"""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            UiPackCodec.decode(archive("""["downloads"]""",
                """[{"type":"list","source":"downloads","row":{"type":"button","label":"Play","action":"play"}}]"""))
        }
    }

    @Test fun acceptsOnlyTheManifestAndBoundedImageEntries() {
        assertThrows(IllegalArgumentException::class.java) {
            UiPackCodec.decode(archive("[]", "[]", "extension.js" to "arbitrary content"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            UiPackCodec.decode(archive("[]", "[]", "assets/test.png" to "x".repeat(128 * 1024 + 1)))
        }
    }
}
