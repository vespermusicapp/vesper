package vesper.mcp

import org.json.JSONArray
import org.json.JSONObject

private val tools = mapOf(
    "now_playing" to "Read the current track, artist, playback state, position and duration in milliseconds.",
    "up_next" to "List up to 20 upcoming titles and artists in Vesper queue order.",
    "resume" to "Resume the current queue.",
    "pause" to "Pause the current track.",
    "next" to "Skip to the next track.",
    "previous" to "Go back using Vesper's previous button."
)

private fun scope(tool: String) = when (tool) {
    "now_playing" -> "playback.read"
    "up_next" -> "queue.read"
    else -> "playback.control"
}

internal fun rpc(body: String, scopes: Set<String>, execute: (String) -> String): Reply {
    val msg = runCatching { JSONObject(body) }.getOrNull()
    val id = msg?.opt("id")
    fun failure(code: Int, reason: String, status: Int = 200) = Reply(status,
        json("jsonrpc" to "2.0", "id" to id, "error" to json("code" to code, "message" to reason)).toString())
    if (msg == null) return failure(-32700, "Parse error", 400)
    if (msg.optString("jsonrpc") != "2.0" || msg.opt("method") !is String)
        return failure(-32600, "Invalid request", 400)
    val method = msg.getString("method")
    if (id == null && method.startsWith("notifications/")) return Reply(202)
    if (id !is Number && id !is String) return failure(-32600, "Invalid request", 400)
    val params = msg.optJSONObject("params")
    val result = when (method) {
        "initialize" -> {
            val supported = listOf("2025-11-25", "2025-06-18", "2025-03-26")
            val version = params?.optString("protocolVersion")?.takeIf { it in supported } ?: supported.first()
            json("protocolVersion" to version, "capabilities" to json("tools" to json()),
                "serverInfo" to json("name" to "Vesper", "version" to "0.1"))
        }
        "ping" -> json()
        "tools/list" -> json("tools" to JSONArray(tools.filterKeys { scope(it) in scopes }.map { (name, desc) ->
            json("name" to name, "description" to desc, "annotations" to json("readOnlyHint" to (scope(name) != "playback.control")),
                "inputSchema" to json("type" to "object", "properties" to json(), "additionalProperties" to false))
        }))
        "tools/call" -> {
            val name = params?.optString("name") ?: return failure(-32602, "Missing name")
            if (name !in tools || scope(name) !in scopes) return failure(-32602, "Unavailable tool")
            if (params.has("arguments") && params.optJSONObject("arguments")?.length() != 0)
                return failure(-32602, "Expected empty arguments")
            val action = runCatching { execute(name) }
            json("isError" to action.isFailure, "content" to JSONArray().put(
                json("type" to "text", "text" to action.getOrDefault("Playback unavailable"))))
        }
        else -> return failure(-32601, "Method not found")
    }
    return Reply(200, json("jsonrpc" to "2.0", "id" to id, "result" to result).toString())
}
