package `in`.nishantapps.vesper.extensions.unified

import `in`.nishantapps.vesper.extensions.boundedObject
import org.json.JSONArray
import org.json.JSONObject
import vesper.mcp.coreToolNames
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Validates and decodes Vesper API v3 unified extension packages.
 * Explicitly rejects unsupported WebView/DOM/Node/native constructs with
 * user-facing "not possible right now" diagnostics.
 */
internal object UnifiedExtensionCodec {
    const val MAX_PACKAGE_BYTES = 1024 * 1024
    const val MAX_JSON_BYTES = 128 * 1024
    const val MAX_DEPTH = 12
    const val MAX_NODES = 240
    const val MAX_INSTALLED = 16

    private val idPattern = Regex("[a-z][a-z0-9._-]{2,79}")
    private val namespacePattern = Regex("[a-z][a-z0-9_]{1,31}")
    private val toolPattern = Regex("[a-z][a-z0-9_]{1,47}")
    private val eventPattern = Regex("[a-zA-Z0-9_.:-]{1,96}")
    private val hexColorPattern = Regex("#[0-9a-fA-F]{6}")

    private val validNodeTypes = setOf(
        "column", "row", "box", "card", "text", "button", "icon_button",
        "slider", "switch", "chip", "badge", "progress", "artwork",
        "spacer", "divider", "input", "hscroll", "lyrics"
    )
    private val unsupportedNodeTypes = setOf(
        "webview", "html", "iframe", "dom", "canvas", "webgl", "svg_raw", "video_dom", "css"
    )
    private val containerTypes = setOf("column", "row", "box", "card", "hscroll")

    fun normalizeNamespace(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_').take(32)

    fun unpackZip(input: InputStream): UnifiedDecodeResult {
        val bytes = readBounded(input, MAX_PACKAGE_BYTES)
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory && e.name in setOf("manifest.json", "ui.json", "features.json", "mcp.json")) {
                    entries[e.name] = readBounded(zip, MAX_JSON_BYTES)
                }
                zip.closeEntry()
            }
        }
        val manifestRaw = entries["manifest.json"]?.toString(Charsets.UTF_8)
            ?: return UnifiedDecodeResult(
                null,
                listOf(ExtensionDiagnostic(DiagnosticSeverity.ERROR, "MISSING_MANIFEST", "manifest.json", "Package is missing manifest.json."))
            )
        return decodeParts(
            manifestRaw = manifestRaw,
            uiRaw = entries["ui.json"]?.toString(Charsets.UTF_8),
            featuresRaw = entries["features.json"]?.toString(Charsets.UTF_8),
            mcpRaw = entries["mcp.json"]?.toString(Charsets.UTF_8)
        )
    }

    fun decodeParts(
        manifestRaw: String,
        uiRaw: String? = null,
        featuresRaw: String? = null,
        mcpRaw: String? = null
    ): UnifiedDecodeResult {
        val diagnostics = mutableListOf<ExtensionDiagnostic>()
        val manifest = parseManifest(manifestRaw, diagnostics)
            ?: return UnifiedDecodeResult(null, diagnostics)

        val slots = if (!uiRaw.isNullOrBlank()) parseUi(uiRaw, manifest, diagnostics) else emptyList()
        val (actions, subs) = if (!featuresRaw.isNullOrBlank()) parseFeatures(featuresRaw, manifest, diagnostics) else emptyList<UnifiedFeatureAction>() to emptyList()
        val mcpTools = if (!mcpRaw.isNullOrBlank()) parseMcp(mcpRaw, manifest, diagnostics) else emptyList()

        val hasError = diagnostics.any { it.severity == DiagnosticSeverity.ERROR }
        val pkg = if (hasError) null else UnifiedExtensionPackage(
            manifest = manifest,
            slots = slots,
            actions = actions,
            subscriptions = subs,
            mcpTools = mcpTools,
            enabled = false,
            rawManifest = manifestRaw,
            rawUi = uiRaw.orEmpty(),
            rawFeatures = featuresRaw.orEmpty(),
            rawMcp = mcpRaw.orEmpty()
        )
        return UnifiedDecodeResult(pkg, diagnostics)
    }

    private fun parseManifest(raw: String, diagnostics: MutableList<ExtensionDiagnostic>): UnifiedManifest? {
        val obj = runCatching { boundedObject(raw, 8) }.getOrElse {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_JSON", "manifest.json", "Invalid manifest JSON: ${it.message}")
            return null
        }
        if (obj.optDouble("apiVersion", -1.0) != 3.0) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_API_VERSION", "manifest.apiVersion", "Expected apiVersion 3.")
            return null
        }
        val id = cleanText(obj.opt("id"), 80)
        if (id == null || !idPattern.matches(id)) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_ID", "manifest.id", "Invalid extension id.")
            return null
        }
        val name = cleanText(obj.opt("name"), 60)
        if (name == null) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_NAME", "manifest.name", "Extension name must be 1-60 characters.")
            return null
        }
        val version = cleanText(obj.opt("version"), 24) ?: "0.0.0"
        val description = cleanText(obj.opt("description"), 240).orEmpty()
        val ns = cleanText(obj.opt("mcpNamespace"), 32) ?: normalizeNamespace(id)
        if (!namespacePattern.matches(ns)) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_MCP_NAMESPACE", "manifest.mcpNamespace", "Invalid MCP namespace '$ns'.")
        }

        val surfaces = linkedSetOf<ExtensionSurface>()
        val surfaceArr = obj.optJSONArray("surfaces")
        if (surfaceArr == null || surfaceArr.length() == 0) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "MISSING_SURFACES", "manifest.surfaces", "Declare at least one target UI surface.")
        } else {
            for (i in 0 until surfaceArr.length()) {
                val wire = surfaceArr.optString(i)
                val parsed = ExtensionSurface.fromWire(wire)
                if (parsed == null) {
                    diagnostics += ExtensionDiagnostic(
                        DiagnosticSeverity.ERROR,
                        "UNSUPPORTED_SURFACE",
                        "manifest.surfaces[$i]",
                        "Not possible right now: surface '$wire' is not supported by Vesper.",
                        notPossibleRightNow = true
                    )
                } else {
                    surfaces += parsed
                }
            }
        }

        val permissions = linkedSetOf<String>()
        val permArr = obj.optJSONArray("permissions")
        if (permArr != null) {
            for (i in 0 until permArr.length()) {
                val perm = permArr.optString(i)
                if (perm !in unifiedCapabilities) {
                    diagnostics += ExtensionDiagnostic(
                        DiagnosticSeverity.ERROR,
                        "UNAPPROVED_CAPABILITY",
                        "manifest.permissions[$i]",
                        "Not possible right now: capability '$perm' is unapproved or unsupported.",
                        notPossibleRightNow = true
                    )
                } else {
                    permissions += perm
                }
            }
        }
        return if (diagnostics.any { it.severity == DiagnosticSeverity.ERROR }) null
        else UnifiedManifest(id, name, version, description, ns, surfaces, permissions)
    }

    private fun parseUi(
        raw: String,
        manifest: UnifiedManifest,
        diagnostics: MutableList<ExtensionDiagnostic>
    ): List<UnifiedUiSlot> {
        val obj = runCatching { boundedObject(raw, 28) }.getOrElse {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_UI_JSON", "ui.json", "Invalid UI IR JSON: ${it.message}")
            return emptyList()
        }
        if (obj.optDouble("irVersion", -1.0) != 1.0) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_IR_VERSION", "ui.irVersion", "Expected irVersion 1.")
            return emptyList()
        }
        val arr = obj.optJSONArray("slots") ?: return emptyList()
        var nodeCount = 0

        fun parseNode(o: JSONObject, path: String, depth: Int): UnifiedUiNode? {
            nodeCount++
            if (depth > MAX_DEPTH || nodeCount > MAX_NODES) {
                diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "IR_LIMIT_EXCEEDED", path, "UI IR exceeds max depth ($MAX_DEPTH) or node count ($MAX_NODES).")
                return null
            }
            val type = o.optString("type").lowercase()
            if (type in unsupportedNodeTypes) {
                diagnostics += ExtensionDiagnostic(
                    DiagnosticSeverity.ERROR,
                    "UNSUPPORTED_UI_NODE",
                    path,
                    "Not possible right now: '$type' cannot be rendered because Vesper uses native Jetpack Compose only (no WebView/DOM).",
                    notPossibleRightNow = true
                )
                return null
            }
            if (type !in validNodeTypes) {
                diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "UNKNOWN_UI_NODE", path, "Unknown UI IR node type '$type'.")
                return null
            }
            val childArr = o.optJSONArray("children")
            val children = if (childArr == null) emptyList() else {
                if (type !in containerTypes && childArr.length() > 0) {
                    diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_CHILDREN", path, "Node '$type' cannot have children.")
                }
                (0 until minOf(childArr.length(), 60)).mapNotNull { i ->
                    childArr.optJSONObject(i)?.let { parseNode(it, "$path.children[$i]", depth + 1) }
                }
            }
            val event = (o.opt("event") as? String)?.takeIf { eventPattern.matches(it) }
            val bg = (o.opt("background") as? String)?.takeIf { it == "glass" || hexColorPattern.matches(it) }
            val color = (o.opt("color") as? String)?.takeIf { hexColorPattern.matches(it) }
            val maxVal = o.optDouble("max", 1.0).takeIf { it.isFinite() && it > 0.0 }?.toFloat() ?: 1f
            val curVal = o.optDouble("value", 0.0).takeIf { it.isFinite() }?.toFloat()?.coerceIn(0f, maxVal) ?: 0f
            return UnifiedUiNode(
                type = type,
                text = (o.opt("text") as? String).orEmpty().take(600),
                event = event,
                argument = o.opt("argument"),
                children = children,
                padding = o.optInt("padding", 0).coerceIn(0, 48),
                gap = o.optInt("gap", 8).coerceIn(0, 40),
                radius = o.optInt("radius", 18).coerceIn(0, 48),
                size = o.optInt("size", 14).coerceIn(10, 56),
                width = o.optInt("width", 0).coerceIn(0, 480),
                height = o.optInt("height", 0).coerceIn(0, 480),
                weight = o.optDouble("weight", 0.0).takeIf { it.isFinite() && it >= 0.0 }?.toFloat()?.coerceAtMost(10f) ?: 0f,
                bold = o.optBoolean("bold", false),
                secondary = o.optBoolean("secondary", false),
                background = bg,
                color = color,
                icon = (o.opt("icon") as? String)?.take(32),
                artworkKey = (o.opt("artworkKey") as? String)?.take(96),
                maxLines = o.optInt("maxLines", 0).coerceIn(0, 10),
                align = (o.opt("align") as? String)?.takeIf { it in setOf("start", "center", "end") },
                value = curVal,
                max = maxVal,
                checked = o.optBoolean("checked", false),
                enabled = o.optBoolean("enabled", true),
                selected = o.optBoolean("selected", false),
                placeholder = (o.opt("placeholder") as? String).orEmpty().take(120)
            )
        }

        val slots = mutableListOf<UnifiedUiSlot>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val slotId = cleanText(s.opt("id"), 64) ?: "slot_$i"
            val wireSurface = s.optString("surface")
            val surface = ExtensionSurface.fromWire(wireSurface)
            if (surface == null || surface !in manifest.surfaces) {
                diagnostics += ExtensionDiagnostic(
                    DiagnosticSeverity.ERROR,
                    "UNDECLARED_SURFACE",
                    "ui.slots[$i].surface",
                    "Slot '$slotId' targets '$wireSurface', which is not declared in manifest.surfaces."
                )
                continue
            }
            val rootObj = s.optJSONObject("root") ?: continue
            val root = parseNode(rootObj, "ui.slots[$i].root", 0) ?: continue
            slots += UnifiedUiSlot(
                id = slotId,
                surface = surface,
                title = (s.opt("title") as? String).orEmpty().take(60),
                mode = (s.opt("mode") as? String)?.takeIf { it in setOf("append", "prepend", "overlay", "replace") } ?: "append",
                order = s.optInt("order", i),
                root = root
            )
        }
        return slots
    }

    private fun parseFeatures(
        raw: String,
        manifest: UnifiedManifest,
        diagnostics: MutableList<ExtensionDiagnostic>
    ): Pair<List<UnifiedFeatureAction>, List<UnifiedStateSubscription>> {
        val obj = runCatching { boundedObject(raw, 12) }.getOrElse {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_FEATURES_JSON", "features.json", "Invalid features JSON: ${it.message}")
            return emptyList<UnifiedFeatureAction>() to emptyList()
        }
        if (obj.optDouble("featuresVersion", -1.0) != 1.0) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_FEATURES_VERSION", "features.featuresVersion", "Expected featuresVersion 1.")
            return emptyList<UnifiedFeatureAction>() to emptyList()
        }
        val actions = mutableListOf<UnifiedFeatureAction>()
        val actionsArr = obj.optJSONArray("actions")
        if (actionsArr != null) {
            for (i in 0 until actionsArr.length()) {
                val a = actionsArr.optJSONObject(i) ?: continue
                val id = cleanText(a.opt("id"), 64) ?: continue
                val kind = cleanText(a.opt("kind"), 48) ?: continue
                val reqCap = (a.opt("requiredCapability") as? String)?.takeIf { it.isNotBlank() }
                if (reqCap != null && reqCap !in manifest.permissions) {
                    diagnostics += ExtensionDiagnostic(
                        DiagnosticSeverity.ERROR,
                        "MISSING_CAPABILITY",
                        "features.actions[$i].requiredCapability",
                        "Action '$id' requires '$reqCap', which is not declared in manifest.permissions."
                    )
                    continue
                }
                val stepsArr = a.optJSONArray("steps")
                val steps = if (stepsArr == null) emptyList() else (0 until stepsArr.length()).mapNotNull { idx ->
                    val st = stepsArr.optJSONObject(idx) ?: return@mapNotNull null
                    val stepAction = cleanText(st.opt("action"), 48) ?: return@mapNotNull null
                    UnifiedFeatureStep(stepAction, st.opt("argument"))
                }
                actions += UnifiedFeatureAction(
                    id = id,
                    title = cleanText(a.opt("title"), 80) ?: id,
                    kind = kind,
                    requiredCapability = reqCap,
                    argument = a.opt("argument"),
                    steps = steps
                )
            }
        }
        val subs = mutableListOf<UnifiedStateSubscription>()
        val subsArr = obj.optJSONArray("subscriptions")
        if (subsArr != null) {
            for (i in 0 until subsArr.length()) {
                val s = subsArr.optJSONObject(i) ?: continue
                val id = cleanText(s.opt("id"), 64) ?: continue
                val source = cleanText(s.opt("source"), 32) ?: continue
                val reqCap = cleanText(s.opt("requiredCapability"), 48) ?: continue
                if (reqCap !in manifest.permissions) {
                    diagnostics += ExtensionDiagnostic(
                        DiagnosticSeverity.ERROR,
                        "MISSING_CAPABILITY",
                        "features.subscriptions[$i].requiredCapability",
                        "Subscription '$id' requires '$reqCap', which is not declared in manifest.permissions."
                    )
                    continue
                }
                val fieldArr = s.optJSONArray("fields")
                val fields = if (fieldArr == null) emptyList() else (0 until fieldArr.length()).map { fieldArr.optString(it) }
                subs += UnifiedStateSubscription(id, source, reqCap, fields)
            }
        }
        return actions to subs
    }

    private fun parseMcp(
        raw: String,
        manifest: UnifiedManifest,
        diagnostics: MutableList<ExtensionDiagnostic>
    ): List<UnifiedMcpToolSpec> {
        val obj = runCatching { boundedObject(raw, 12) }.getOrElse {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_MCP_JSON", "mcp.json", "Invalid MCP JSON: ${it.message}")
            return emptyList()
        }
        if (obj.optDouble("mcpVersion", -1.0) != 1.0) {
            diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_MCP_VERSION", "mcp.mcpVersion", "Expected mcpVersion 1.")
            return emptyList()
        }
        val toolsArr = obj.optJSONArray("tools") ?: return emptyList()
        if (toolsArr.length() > 0 && "mcp.tools" !in manifest.permissions) {
            diagnostics += ExtensionDiagnostic(
                DiagnosticSeverity.ERROR,
                "MISSING_MCP_CAPABILITY",
                "mcp.tools",
                "Extension declares MCP tools without requesting 'mcp.tools' in manifest.permissions."
            )
            return emptyList()
        }
        val core = coreToolNames()
        val result = mutableListOf<UnifiedMcpToolSpec>()
        for (i in 0 until toolsArr.length()) {
            val t = toolsArr.optJSONObject(i) ?: continue
            val name = cleanText(t.opt("name"), 48) ?: continue
            if (name in core) {
                diagnostics += ExtensionDiagnostic(
                    DiagnosticSeverity.ERROR,
                    "CORE_MCP_OVERRIDE_FORBIDDEN",
                    "mcp.tools[$i].name",
                    "Not possible right now: cannot override core Vesper MCP tool '$name'.",
                    notPossibleRightNow = true
                )
                continue
            }
            if (!toolPattern.matches(name)) {
                diagnostics += ExtensionDiagnostic(DiagnosticSeverity.ERROR, "INVALID_MCP_TOOL_NAME", "mcp.tools[$i].name", "Invalid tool name '$name'.")
                continue
            }
            val scope = cleanText(t.opt("scope"), 48) ?: "playback.read"
            if (scope !in manifest.permissions) {
                diagnostics += ExtensionDiagnostic(
                    DiagnosticSeverity.ERROR,
                    "MISSING_CAPABILITY",
                    "mcp.tools[$i].scope",
                    "MCP tool '$name' requires scope '$scope', missing from manifest.permissions."
                )
                continue
            }
            val fieldsObj = t.optJSONObject("fields")
            val fields = linkedMapOf<String, UnifiedMcpFieldSpec>()
            fieldsObj?.keys()?.forEach { key ->
                val f = fieldsObj.optJSONObject(key) ?: return@forEach
                fields[key] = UnifiedMcpFieldSpec(
                    type = f.optString("type", "string"),
                    required = f.optBoolean("required", false),
                    maxLength = f.optInt("maxLength", 256).coerceIn(1, 2000),
                    description = f.optString("description", "")
                )
            }
            val handlerObj = t.optJSONObject("handler") ?: JSONObject()
            val handlerKind = handlerObj.optString("kind", "static_template")
            val handlerRef = when (handlerKind) {
                "feature_action" -> handlerObj.optString("actionId")
                "state_snapshot" -> handlerObj.optString("source")
                else -> handlerObj.optString("template")
            }
            result += UnifiedMcpToolSpec(
                name = name,
                description = (t.opt("description") as? String).orEmpty().take(240),
                scope = scope,
                readOnly = t.optBoolean("readOnly", false),
                destructive = t.optBoolean("destructive", false),
                fields = fields,
                handlerKind = handlerKind,
                handlerRef = handlerRef
            )
        }
        return result
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            require(out.size() + n <= limit) { "Extension exceeds size limit ($limit bytes)." }
            out.write(buf, 0, n)
        }
    }

    private fun cleanText(raw: Any?, max: Int): String? =
        (raw as? String)?.takeIf {
            it.isNotBlank() && it.length <= max &&
                it.none { c -> c.isISOControl() || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069' }
        }
}
