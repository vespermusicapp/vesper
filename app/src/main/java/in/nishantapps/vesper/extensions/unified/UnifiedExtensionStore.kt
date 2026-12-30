package `in`.nishantapps.vesper.extensions.unified

import android.content.Context
import android.util.AtomicFile
import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.ActiveAudioQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import vesper.mcp.McpExtensionField
import vesper.mcp.McpExtensionRegistry
import vesper.mcp.McpExtensionTool
import vesper.mcp.McpToolError
import java.io.File

/**
 * Atomic, backup-excluded store for unified Vesper API v3 extensions.
 * Syncs enabled extensions' namespaced MCP tools into the existing [McpExtensionRegistry].
 */
internal object UnifiedExtensionStore {
    private val mutex = Mutex()
    private var loaded = false
    private val mutableItems = MutableStateFlow<List<UnifiedExtensionPackage>>(emptyList())
    val items = mutableItems.asStateFlow()

    private fun storeFile(context: Context): AtomicFile =
        AtomicFile(File(context.noBackupFilesDir, "unified_extensions_v3.json"))

    private fun load(context: Context) {
        if (loaded) return
        val file = storeFile(context)
        if (file.baseFile.exists()) {
            val decoded = runCatching {
                val raw = file.openRead().use { it.readBytes().toString(Charsets.UTF_8) }
                val arr = JSONArray(raw)
                (0 until minOf(arr.length(), UnifiedExtensionCodec.MAX_INSTALLED)).mapNotNull { i ->
                    val row = arr.optJSONObject(i) ?: return@mapNotNull null
                    val res = UnifiedExtensionCodec.decodeParts(
                        manifestRaw = row.optString("manifest"),
                        uiRaw = row.optString("ui").takeIf { it.isNotBlank() },
                        featuresRaw = row.optString("features").takeIf { it.isNotBlank() },
                        mcpRaw = row.optString("mcp").takeIf { it.isNotBlank() }
                    )
                    res.pkg?.copy(enabled = row.optBoolean("enabled", false))
                }
            }.getOrDefault(emptyList())
            mutableItems.value = decoded
        }
        loaded = true
    }

    private fun persist(context: Context, list: List<UnifiedExtensionPackage>) {
        val encoded = JSONArray().apply {
            list.forEach { pkg ->
                put(
                    JSONObject()
                        .put("manifest", pkg.rawManifest)
                        .put("ui", pkg.rawUi)
                        .put("features", pkg.rawFeatures)
                        .put("mcp", pkg.rawMcp)
                        .put("enabled", pkg.enabled)
                )
            }
        }.toString()
        val f = storeFile(context)
        val out = f.startWrite()
        try {
            out.write(encoded.toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }

    suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
        if (!FeatureFlags.EXTENSIONS) return@withContext
        mutex.withLock { load(context) }
    }

    suspend fun install(context: Context, pkg: UnifiedExtensionPackage) = withContext(Dispatchers.IO) {
        if (!FeatureFlags.EXTENSIONS) return@withContext
        mutex.withLock {
            load(context)
            val next = mutableItems.value.filterNot { it.manifest.id == pkg.manifest.id } + pkg.copy(enabled = false)
            require(next.size <= UnifiedExtensionCodec.MAX_INSTALLED) { "Maximum installed extensions reached." }
            persist(context, next)
            mutableItems.value = next
        }
    }

    suspend fun setEnabled(context: Context, id: String, enabled: Boolean, room: RoomModel? = null) = withContext(Dispatchers.IO) {
        if (!FeatureFlags.EXTENSIONS) {
            McpExtensionRegistry.unregisterExtension(id)
            return@withContext
        }
        mutex.withLock {
            load(context)
            val next = mutableItems.value.map {
                if (it.manifest.id == id) it.copy(enabled = enabled) else it
            }
            persist(context, next)
            mutableItems.value = next
            val target = next.firstOrNull { it.manifest.id == id }
            if (target != null) {
                if (enabled) registerMcpTools(target, room)
                else McpExtensionRegistry.unregisterExtension(id)
            }
        }
    }

    suspend fun remove(context: Context, id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            load(context)
            McpExtensionRegistry.unregisterExtension(id)
            val next = mutableItems.value.filterNot { it.manifest.id == id }
            persist(context, next)
            mutableItems.value = next
        }
    }

    fun slotsFor(surface: ExtensionSurface): List<Pair<UnifiedExtensionPackage, UnifiedUiSlot>> =
        mutableItems.value
            .filter { it.enabled && surface in it.manifest.surfaces }
            .flatMap { pkg -> pkg.slots.filter { it.surface == surface }.map { pkg to it } }
            .sortedBy { it.second.order }

    fun syncMcpTools(room: RoomModel?) {
        if (!FeatureFlags.EXTENSIONS) {
            McpExtensionRegistry.clear()
            return
        }
        mutableItems.value.filter { it.enabled }.forEach { registerMcpTools(it, room) }
    }

    private fun registerMcpTools(pkg: UnifiedExtensionPackage, room: RoomModel?) {
        if ("mcp.tools" !in pkg.manifest.permissions || pkg.mcpTools.isEmpty()) {
            McpExtensionRegistry.unregisterExtension(pkg.manifest.id)
            return
        }
        val tools = pkg.mcpTools.map { spec ->
            McpExtensionTool(
                extensionId = pkg.manifest.id,
                namespace = pkg.manifest.mcpNamespace,
                localName = spec.name,
                scope = spec.scope,
                description = spec.description,
                readOnly = spec.readOnly,
                destructive = spec.destructive,
                fields = spec.fields.mapValues { (_, f) ->
                    McpExtensionField(f.type, f.required, f.maxLength, f.description)
                },
                handler = { args ->
                    executeMcpTool(pkg, spec, room, args)
                }
            )
        }
        McpExtensionRegistry.register(pkg.manifest.id, pkg.manifest.mcpNamespace, tools)
    }

    private suspend fun executeMcpTool(
        pkg: UnifiedExtensionPackage,
        spec: UnifiedMcpToolSpec,
        room: RoomModel?,
        @Suppress("UNUSED_PARAMETER") args: JSONObject
    ): String {
        return when (spec.handlerKind) {
            "static_template" -> spec.handlerRef
            "state_snapshot" -> {
                if (spec.handlerRef == "audioQuality") {
                    val q = ActiveAudioQuality.current.value
                    JSONObject()
                        .put("codec", q?.codec ?: "unknown")
                        .put("bitrateKbps", q?.bitrateKbps ?: 0)
                        .put("sampleRateHz", q?.sampleRateHz ?: 0)
                        .toString()
                } else {
                    if (room == null) throw McpToolError("Open Vesper to read '${spec.handlerRef}'.")
                    val track = room.currentRecord?.tracks?.getOrNull(room.trackIndex)
                    JSONObject()
                        .put("source", spec.handlerRef)
                        .put("title", track?.title.orEmpty())
                        .put("playing", room.playing)
                        .toString()
                }
            }
            "feature_action" -> {
                if (room == null) throw McpToolError("Open Vesper to execute '${spec.handlerRef}'.")
                val action = pkg.actions.firstOrNull { it.id == spec.handlerRef }
                    ?: throw McpToolError("Feature action '${spec.handlerRef}' not found.")
                UnifiedFeatureExecutor.execute(pkg, action, room)
                JSONObject().put("executed", action.id).put("extension", pkg.manifest.id).toString()
            }
            else -> throw McpToolError("Unsupported handler kind '${spec.handlerKind}'.")
        }
    }
}
