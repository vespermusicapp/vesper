package vesper.mcp

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Namespaced registry for MCP tool add-ons contributed by Vesper extensions (API v3).
 *
 * Extends Vesper's existing MCP server without replacing core playback/library tools.
 * Rules enforced:
 *  - Every tool name is strictly namespaced as `<namespace>__<tool>`.
 *  - Core tool names and un-namespaced names are rejected (no silent overrides).
 *  - Scope checks reuse Vesper's OAuth scope model.
 */
internal data class McpExtensionField(
    val type: String,
    val required: Boolean = false,
    val limit: Int = 256,
    val description: String = ""
) {
    fun valid(value: Any?): Boolean = when (type) {
        "string" -> value is String && value.length <= limit
        "integer" -> value is Number && value.toDouble() == value.toInt().toDouble() && value.toInt() >= 0
        "boolean" -> value is Boolean
        else -> false
    }
}

internal data class McpExtensionTool(
    val extensionId: String,
    val namespace: String,
    val localName: String,
    val scope: String,
    val description: String,
    val readOnly: Boolean = false,
    val destructive: Boolean = false,
    val fields: Map<String, McpExtensionField> = emptyMap(),
    val handler: suspend (JSONObject) -> String
) {
    val qualifiedName: String = "${namespace}__${localName}"
}

internal data class McpRegistrationResult(
    val registered: List<String>,
    val rejected: Map<String, String>
)

internal object McpExtensionRegistry {
    private val namespacePattern = Regex("[a-z][a-z0-9_]{1,31}")
    private val localNamePattern = Regex("[a-z][a-z0-9_]{1,47}")
    private val byQualifiedName = ConcurrentHashMap<String, McpExtensionTool>()
    private val coreNames: Set<String> get() = coreToolNames()

    /**
     * Register a batch of tools for an extension. Rejects:
     *  - invalid namespaces or local names
     *  - collisions with core Vesper MCP tools (e.g. `now_playing`, `pause`)
     *  - collisions with another extension's qualified tool name
     */
    fun register(
        extensionId: String,
        namespace: String,
        tools: List<McpExtensionTool>
    ): McpRegistrationResult {
        val registered = mutableListOf<String>()
        val rejected = linkedMapOf<String, String>()
        if (!namespacePattern.matches(namespace)) {
            tools.forEach { rejected[it.localName] = "Invalid MCP namespace '$namespace'." }
            return McpRegistrationResult(registered, rejected)
        }
        // Clear stale registrations for this extension first so updates are atomic per extension.
        unregisterExtension(extensionId)
        for (tool in tools) {
            when {
                tool.extensionId != extensionId || tool.namespace != namespace ->
                    rejected[tool.localName] = "Extension ID/namespace mismatch."
                !localNamePattern.matches(tool.localName) ->
                    rejected[tool.localName] = "Invalid local tool name '${tool.localName}'."
                tool.localName in coreNames || tool.qualifiedName in coreNames ->
                    rejected[tool.localName] = "Cannot override core Vesper MCP tool '${tool.localName}'."
                byQualifiedName[tool.qualifiedName]?.let { it.extensionId != extensionId } == true ->
                    rejected[tool.localName] = "Tool '${tool.qualifiedName}' is already registered by another extension."
                else -> {
                    byQualifiedName[tool.qualifiedName] = tool
                    registered += tool.qualifiedName
                }
            }
        }
        return McpRegistrationResult(registered, rejected)
    }

    fun unregisterExtension(extensionId: String) {
        byQualifiedName.entries.removeIf { it.value.extensionId == extensionId }
    }

    fun clear() {
        byQualifiedName.clear()
    }

    fun list(scopes: Set<String>): List<McpExtensionTool> =
        byQualifiedName.values
            .filter { it.scope in scopes }
            .sortedBy { it.qualifiedName }

    fun find(qualifiedName: String): McpExtensionTool? =
        if ("__" in qualifiedName) byQualifiedName[qualifiedName] else null

    fun isRegistered(qualifiedName: String): Boolean = find(qualifiedName) != null

    suspend fun execute(qualifiedName: String, args: JSONObject): String {
        val tool = find(qualifiedName)
            ?: throw McpToolError("Extension tool '$qualifiedName' is unavailable or disabled.", "extension_tool_unavailable")
        return tool.handler(args)
    }
}
