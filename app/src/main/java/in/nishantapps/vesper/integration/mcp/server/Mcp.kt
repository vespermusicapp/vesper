package vesper.mcp

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal class McpToolError(message: String, val diagnostic: String = "tool_rejected") : IllegalStateException(message)

private data class Field(val type: String, val required: Boolean, val limit: Int = 0)
private data class Tool(val scope: String, val description: String, val readOnly: Boolean = false,
                        val destructive: Boolean = false, val fields: Map<String, Field> = emptyMap())

private fun str(limit: Int, required: Boolean = true) = Field("string", required, limit)
private fun number(required: Boolean = true) = Field("integer", required)
private fun flag(required: Boolean = false) = Field("boolean", required)

private val playlist = "playlist_id" to str(64)
private val track = "track_id" to str(160)
private val page = arrayOf("offset" to number(false), "limit" to number(false))

private val tools = linkedMapOf(
    "now_playing" to Tool("playback.read", "Read the current track and playback position.", readOnly = true),
    "up_next" to Tool("queue.read", "List up to 20 upcoming tracks.", readOnly = true),
    "resume" to Tool("playback.control", "Resume the current queue."),
    "pause" to Tool("playback.control", "Pause the current track."),
    "next" to Tool("playback.control", "Skip to the next track."),
    "previous" to Tool("playback.control", "Go back using Vesper's previous button."),
    "seek" to Tool("playback.control", "Seek to a position in the current track in milliseconds.",
        fields = mapOf("position_ms" to number())),
    "search_tracks" to Tool("library.read", "Find track IDs by title or artist. Set online to true to search YouTube Music.",
        readOnly = true, fields = mapOf("query" to str(200), "online" to flag())),
    "play_track" to Tool("playback.control", "Play a track ID returned by search, now_playing, or up_next.",
        fields = mapOf(track)),
    "enqueue_track" to Tool("playback.control", "Add a track to the queue. Set play_next to insert it next.",
        fields = mapOf(track, "play_next" to flag())),
    "move_queue_track" to Tool("playback.control", "Move an upcoming song to a zero-based position among upcoming songs.",
        destructive = true, fields = mapOf(track, "position" to number())),
    "remove_queue_track" to Tool("playback.control", "Remove an upcoming track by ID.",
        destructive = true, fields = mapOf(track)),
    "list_playlists" to Tool("library.read", "List local Vesper playlists and their IDs. Default limit 20, maximum 40.",
        readOnly = true, fields = mapOf(*page)),
    "get_playlist" to Tool("library.read", "Read a playlist and a page of its tracks. Default limit 20, maximum 40.",
        readOnly = true, fields = mapOf(playlist, *page)),
    "create_playlist" to Tool("playlist.write", "Create a local Vesper playlist.",
        fields = mapOf("title" to str(100), "description" to str(1000, false))),
    "update_playlist" to Tool("playlist.write", "Change a local playlist's title or description. Omitted values stay unchanged.",
        fields = mapOf(playlist, "title" to str(100, false), "description" to str(1000, false))),
    "add_playlist_track" to Tool("playlist.write", "Add a track ID to a local playlist.",
        fields = mapOf(playlist, track)),
    "remove_playlist_track" to Tool("playlist.write", "Remove a track ID from a local playlist.",
        destructive = true, fields = mapOf(playlist, track)),
    "move_playlist_track" to Tool("playlist.write", "Move a track to a zero-based position in a local playlist.",
        destructive = true, fields = mapOf(playlist, track, "position" to number())),
    "play_playlist" to Tool("playback.control", "Play a local playlist from its first track or shuffle it.",
        fields = mapOf(playlist, "shuffle" to flag())),
    "delete_playlist" to Tool("playlist.delete", "Permanently delete a local playlist. Confirm with the user and pass confirm=true.",
        destructive = true, fields = mapOf(playlist, "confirm" to flag(true))),
    "upload_playlist_cover" to Tool("playlist.cover", "Replace playlist cover art with a JPEG, PNG, or WebP up to 20 KiB, encoded as raw base64. Resize before sending.",
        destructive = true, fields = mapOf(playlist, "image_base64" to str(27308))),
    "remove_playlist_cover" to Tool("playlist.cover", "Remove the custom cover and restore automatic artwork.",
        destructive = true, fields = mapOf(playlist))
)

internal fun coreToolNames(): Set<String> = tools.keys

internal fun rpcOperation(body: String): String {
    val rpc = runCatching { JSONObject(body) }.getOrNull() ?: return "invalid_json"
    return when (val method = rpc.optString("method")) {
        "tools/call" -> {
            val tool = rpc.optJSONObject("params")?.optString("name")
            if (tool != null && (tool in tools || McpExtensionRegistry.isRegistered(tool))) "$method/$tool" else method
        }
        "initialize", "notifications/initialized", "notifications/cancelled",
        "tools/list", "ping", "prompts/list", "resources/list", "resources/templates/list" -> method
        else -> "other"
    }
}

internal val availableScopes = tools.values.map { it.scope }.distinct()
internal val defaultScope = "playback.read"

private fun Field.valid(value: Any?) = when (type) {
    "string" -> value is String && value.length <= limit
    "integer" -> value is Number && value.toDouble() == value.toInt().toDouble() && value.toInt() >= 0
    "boolean" -> value is Boolean
    else -> false
}

internal suspend fun rpc(body: String, scopes: Set<String>, execute: suspend (String, JSONObject) -> String): Reply {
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
    var diagnostic: String? = null
    val result = when (method) {
        "initialize" -> {
            val supported = listOf("2025-11-25", "2025-06-18", "2025-03-26")
            val version = params?.optString("protocolVersion")?.takeIf { it in supported } ?: supported.first()
            json("protocolVersion" to version, "capabilities" to json("tools" to json()),
                "serverInfo" to json("name" to "Vesper", "version" to "0.2"))
        }
        "ping" -> json()
        "tools/list" -> {
            val entries = tools.filterValues { it.scope in scopes }.map { (name, tool) ->
                val properties = JSONObject()
                tool.fields.forEach { (field, spec) ->
                    properties.put(field, json("type" to spec.type).apply {
                        if (spec.type == "string") put("maxLength", spec.limit)
                        if (spec.type == "integer") put("minimum", 0)
                    })
                }
                json("name" to name, "description" to tool.description,
                    "annotations" to json("readOnlyHint" to tool.readOnly, "destructiveHint" to tool.destructive),
                    "inputSchema" to json("type" to "object", "properties" to properties,
                        "required" to JSONArray(tool.fields.filterValues { it.required }.keys),
                        "additionalProperties" to false))
            } + McpExtensionRegistry.list(scopes).map { extTool ->
                val properties = JSONObject()
                extTool.fields.forEach { (field, spec) ->
                    properties.put(field, json("type" to spec.type).apply {
                        if (spec.type == "string") put("maxLength", spec.limit)
                        if (spec.type == "integer") put("minimum", 0)
                        if (spec.description.isNotBlank()) put("description", spec.description)
                    })
                }
                json("name" to extTool.qualifiedName, "description" to extTool.description,
                    "annotations" to json("readOnlyHint" to extTool.readOnly, "destructiveHint" to extTool.destructive),
                    "inputSchema" to json("type" to "object", "properties" to properties,
                        "required" to JSONArray(extTool.fields.filterValues { it.required }.keys),
                        "additionalProperties" to false))
            }
            json("tools" to JSONArray(entries))
        }
        "tools/call" -> {
            val name = params?.optString("name") ?: return failure(-32602, "Missing name")
            val args = if (params.has("arguments")) {
                params.optJSONObject("arguments") ?: return failure(-32602, "Arguments must be an object")
            } else JSONObject()
            val coreTool = tools[name]?.takeIf { it.scope in scopes }
            val extTool = if (coreTool == null) McpExtensionRegistry.find(name)?.takeIf { it.scope in scopes } else null
            if (coreTool == null && extTool == null) return failure(-32602, "Unavailable tool")
            if (coreTool != null) {
                if (args.keys().asSequence().any { it !in coreTool.fields } ||
                    coreTool.fields.any { (key, field) -> if (args.has(key)) !field.valid(args.opt(key)) else field.required }) {
                    return failure(-32602, "Invalid arguments")
                }
            } else if (extTool != null) {
                if (args.keys().asSequence().any { it !in extTool.fields } ||
                    extTool.fields.any { (key, field) -> if (args.has(key)) !field.valid(args.opt(key)) else field.required }) {
                    return failure(-32602, "Invalid arguments")
                }
            }
            val (output, failed) = try {
                (if (extTool != null) McpExtensionRegistry.execute(name, args) else execute(name, args)) to false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: McpToolError) {
                diagnostic = error.diagnostic
                error.message.orEmpty() to true
            } catch (failure: Exception) {
                diagnostic = "tool_exception:${failure.javaClass.simpleName}"
                "Vesper could not complete the request." to true
            }
            json("isError" to failed, "content" to JSONArray().put(json("type" to "text", "text" to output)))
        }
        else -> return failure(-32601, "Method not found")
    }
    return Reply(200, json("jsonrpc" to "2.0", "id" to id, "result" to result).toString(), diagnostic = diagnostic)
}
