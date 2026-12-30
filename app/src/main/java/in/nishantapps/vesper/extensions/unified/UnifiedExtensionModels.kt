package `in`.nishantapps.vesper.extensions.unified

import org.json.JSONArray
import org.json.JSONObject

/**
 * Any declared UI surface/slot in Vesper that an extension can target.
 * No "home-first" lock-in: extensions may contribute to player chrome,
 * library rows, sheets, overlays, mini-player, search, settings, etc.
 */
internal enum class ExtensionSurface(val wireName: String) {
    HOME("home"),
    SEARCH("search"),
    LIBRARY("library"),
    LIBRARY_ROW("library.row"),
    PLAYER("player"),
    PLAYER_CHROME("player.chrome"),
    MINI_PLAYER("mini_player"),
    SHEET("sheet"),
    OVERLAY("overlay"),
    SETTINGS("settings");

    companion object {
        private val byWire = entries.associateBy { it.wireName }
        fun fromWire(value: String): ExtensionSurface? = byWire[value]
    }
}

internal val unifiedCapabilities = linkedMapOf(
    "playback.read" to "Current song, progress, sound quality and queue metadata",
    "playback.control" to "Play/pause, seek, skip, like and toggle shuffle/repeat",
    "queue.read" to "Upcoming queue metadata",
    "library.read" to "Home recommendations and local library metadata",
    "library.control" to "Open and play visible library entries",
    "playlist.write" to "Create and modify local playlists",
    "search" to "Search music using Vesper",
    "navigation" to "Navigate to Vesper screens and open built-in panels",
    "player.panels" to "Open built-in player panels and song actions",
    "mcp.tools" to "Register namespaced MCP tools extending Vesper's existing MCP server",
    "ui.overlay" to "Render native Compose overlays and sheets"
)

internal enum class DiagnosticSeverity { ERROR, WARNING }

internal data class ExtensionDiagnostic(
    val severity: DiagnosticSeverity,
    val code: String,
    val path: String,
    val message: String,
    val notPossibleRightNow: Boolean = false
)

internal data class UnifiedManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String = "",
    val mcpNamespace: String,
    val surfaces: Set<ExtensionSurface>,
    val permissions: Set<String>
) {
    fun toJson(): JSONObject = JSONObject()
        .put("apiVersion", 3)
        .put("id", id)
        .put("name", name)
        .put("version", version)
        .put("description", description)
        .put("mcpNamespace", mcpNamespace)
        .put("surfaces", JSONArray(surfaces.map { it.wireName }))
        .put("permissions", JSONArray(permissions.toList()))
}

internal data class UnifiedUiNode(
    val type: String,
    val text: String = "",
    val event: String? = null,
    val argument: Any? = null,
    val children: List<UnifiedUiNode> = emptyList(),
    val padding: Int = 0,
    val gap: Int = 8,
    val radius: Int = 18,
    val size: Int = 14,
    val width: Int = 0,
    val height: Int = 0,
    val weight: Float = 0f,
    val bold: Boolean = false,
    val secondary: Boolean = false,
    val background: String? = null,
    val color: String? = null,
    val icon: String? = null,
    val artworkKey: String? = null,
    val maxLines: Int = 0,
    val align: String? = null,
    val value: Float = 0f,
    val max: Float = 1f,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val placeholder: String = ""
)

internal data class UnifiedUiSlot(
    val id: String,
    val surface: ExtensionSurface,
    val title: String = "",
    val mode: String = "append",
    val order: Int = 0,
    val root: UnifiedUiNode
)

internal data class UnifiedFeatureStep(
    val action: String,
    val argument: Any? = null
)

internal data class UnifiedFeatureAction(
    val id: String,
    val title: String,
    val kind: String,
    val requiredCapability: String? = null,
    val argument: Any? = null,
    val steps: List<UnifiedFeatureStep> = emptyList()
)

internal data class UnifiedStateSubscription(
    val id: String,
    val source: String,
    val requiredCapability: String,
    val fields: List<String>
)

internal data class UnifiedMcpFieldSpec(
    val type: String,
    val required: Boolean = false,
    val maxLength: Int = 256,
    val description: String = ""
)

internal data class UnifiedMcpToolSpec(
    val name: String,
    val description: String,
    val scope: String,
    val readOnly: Boolean = false,
    val destructive: Boolean = false,
    val fields: Map<String, UnifiedMcpFieldSpec> = emptyMap(),
    val handlerKind: String,
    val handlerRef: String
)

internal data class UnifiedExtensionPackage(
    val manifest: UnifiedManifest,
    val slots: List<UnifiedUiSlot> = emptyList(),
    val actions: List<UnifiedFeatureAction> = emptyList(),
    val subscriptions: List<UnifiedStateSubscription> = emptyList(),
    val mcpTools: List<UnifiedMcpToolSpec> = emptyList(),
    val enabled: Boolean = false,
    val rawManifest: String = "",
    val rawUi: String = "",
    val rawFeatures: String = "",
    val rawMcp: String = ""
)

internal data class UnifiedDecodeResult(
    val pkg: UnifiedExtensionPackage?,
    val diagnostics: List<ExtensionDiagnostic>
) {
    val ok: Boolean get() = pkg != null && diagnostics.none { it.severity == DiagnosticSeverity.ERROR }
}
