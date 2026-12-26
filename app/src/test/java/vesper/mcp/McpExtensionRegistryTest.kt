import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import vesper.mcp.*

class McpExtensionRegistryTest {
    @After fun cleanup() {
        McpExtensionRegistry.clear()
    }

    @Test fun registersNamespacedToolsAndBlocksCoreOverrides() = runBlocking {
        val result = McpExtensionRegistry.register(
            extensionId = "vesper.example.studio_bar",
            namespace = "studio_bar",
            tools = listOf(
                McpExtensionTool(
                    extensionId = "vesper.example.studio_bar",
                    namespace = "studio_bar",
                    localName = "audio_status",
                    scope = "playback.read",
                    description = "Read audio quality summary.",
                    readOnly = true
                ) { "FLAC 24-bit" },
                McpExtensionTool(
                    extensionId = "vesper.example.studio_bar",
                    namespace = "studio_bar",
                    localName = "pause",
                    scope = "playback.control",
                    description = "Attempted override."
                ) { "should-never-run" }
            )
        )

        assertEquals(listOf("studio_bar__audio_status"), result.registered)
        assertTrue(result.rejected.containsKey("pause"))
        assertTrue(result.rejected.getValue("pause").contains("Cannot override core Vesper MCP tool"))

        val listReply = rpc(
            json("jsonrpc" to "2.0", "id" to 1, "method" to "tools/list").toString(),
            setOf("playback.read")
        ) { _, _ -> error("core executor should not be called") }
        val toolNames = JSONObject(listReply.body).getJSONObject("result").getJSONArray("tools")
            .let { arr -> (0 until arr.length()).map { arr.getJSONObject(it).getString("name") } }
        assertTrue("now_playing" in toolNames)
        assertTrue("studio_bar__audio_status" in toolNames)

        val callReply = rpc(
            json(
                "jsonrpc" to "2.0",
                "id" to 2,
                "method" to "tools/call",
                "params" to json("name" to "studio_bar__audio_status", "arguments" to JSONObject())
            ).toString(),
            setOf("playback.read")
        ) { _, _ -> error("core executor should not be called") }
        val content = JSONObject(callReply.body).getJSONObject("result").getJSONArray("content")
            .getJSONObject(0).getString("text")
        assertEquals("FLAC 24-bit", content)
    }

    @Test fun enforcesScopesOnExtensionTools() = runBlocking {
        McpExtensionRegistry.register(
            extensionId = "vesper.example.scoped",
            namespace = "scoped",
            tools = listOf(
                McpExtensionTool(
                    extensionId = "vesper.example.scoped",
                    namespace = "scoped",
                    localName = "secret_op",
                    scope = "playback.control",
                    description = "Needs control scope."
                ) { "done" }
            )
        )
        val reply = rpc(
            json(
                "jsonrpc" to "2.0",
                "id" to 3,
                "method" to "tools/call",
                "params" to json("name" to "scoped__secret_op", "arguments" to JSONObject())
            ).toString(),
            setOf("playback.read")
        ) { _, _ -> "core" }
        assertTrue(JSONObject(reply.body).has("error"))
    }
}
