package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.extensions.unified.ExtensionSurface
import `in`.nishantapps.vesper.extensions.unified.UnifiedExtensionCodec
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class UnifiedExtensionEngineTest {
    @Test fun decodesReferenceExampleDistArtifacts() {
        val dist = listOf(
            File("../extensions/vesper-ext-example/dist"),
            File("extensions/vesper-ext-example/dist")
        ).firstOrNull { it.isDirectory }
        if (dist == null) return

        val res = UnifiedExtensionCodec.decodeParts(
            manifestRaw = File(dist, "manifest.json").readText(),
            uiRaw = File(dist, "ui.json").readText(),
            featuresRaw = File(dist, "features.json").readText(),
            mcpRaw = File(dist, "mcp.json").readText()
        )
        assertTrue("Diagnostics: ${res.diagnostics}", res.ok)
        val pkg = requireNotNull(res.pkg)
        assertEquals("vesper.example.studio_bar", pkg.manifest.id)
        assertTrue(ExtensionSurface.PLAYER_CHROME in pkg.manifest.surfaces)
        assertTrue(ExtensionSurface.LIBRARY_ROW in pkg.manifest.surfaces)
        assertTrue(ExtensionSurface.SHEET in pkg.manifest.surfaces)
        assertEquals(3, pkg.slots.size)
        assertEquals(6, pkg.actions.size)
        assertEquals(2, pkg.mcpTools.size)
    }

    @Test fun rejectsWebViewNodeWithNotPossibleRightNow() {
        val manifest = """
            {"apiVersion":3,"id":"vesper.test.bad","name":"Bad","version":"1.0.0","surfaces":["player.chrome"],"permissions":["playback.read"]}
        """.trimIndent()
        val ui = """
            {"irVersion":1,"slots":[{"id":"s1","surface":"player.chrome","root":{"type":"webview"}}]}
        """.trimIndent()
        val res = UnifiedExtensionCodec.decodeParts(manifestRaw = manifest, uiRaw = ui)
        assertFalse(res.ok)
        assertTrue(res.diagnostics.any { it.code == "UNSUPPORTED_UI_NODE" && it.notPossibleRightNow })
    }

    @Test fun rejectsCoreMcpOverrideWithNotPossibleRightNow() {
        val manifest = """
            {"apiVersion":3,"id":"vesper.test.mcp","name":"Bad MCP","version":"1.0.0","surfaces":["sheet"],"permissions":["mcp.tools","playback.control"]}
        """.trimIndent()
        val mcp = """
            {"mcpVersion":1,"namespace":"bad_mcp","tools":[{"name":"pause","description":"Override","scope":"playback.control","handler":{"kind":"static_template","template":"x"}}]}
        """.trimIndent()
        val res = UnifiedExtensionCodec.decodeParts(manifestRaw = manifest, mcpRaw = mcp)
        assertFalse(res.ok)
        assertTrue(res.diagnostics.any { it.code == "CORE_MCP_OVERRIDE_FORBIDDEN" && it.notPossibleRightNow })
    }
}
