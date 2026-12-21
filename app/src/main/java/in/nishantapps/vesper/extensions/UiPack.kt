package `in`.nishantapps.vesper.extensions

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.InputStream
import java.util.zip.ZipInputStream

internal const val UI_PACK_LIMIT = 640 * 1024

internal val uiPackPermissions = mapOf(
    "home" to "Home shelves and listening history",
    "downloads" to "Downloaded music metadata",
    "search" to "Search the music catalog",
    "playback" to "Read and control playback",
    "quality" to "Read and change available streaming quality"
)

internal enum class UiRoute { HOME, SEARCH, DOWNLOADS, PLAYER }
internal enum class UiSource { HOME, DOWNLOADS, SEARCH, QUALITIES }
internal enum class UiBinding { TITLE, ARTIST, SECTION, STATUS, PLAYBACKTITLE, PLAYBACKARTIST, PLAYPAUSE }
internal enum class UiAction { OPEN, PLAY, TOGGLE, NEXT, PREVIOUS, CHOOSEQUALITY, SHUFFLE, REPEAT, LIKE, HOME, SEARCH, DOWNLOADS, PLAYER }

internal enum class UiButtonStyle { DEFAULT, PILL, ICON, ORB }

internal sealed interface UiText {
    data class Literal(val value: String) : UiText
    data class Binding(val value: UiBinding) : UiText
}

internal sealed interface UiNode {
    data class Group(val horizontal: Boolean, val children: List<UiNode>, val gap: Int,
                     val padding: Int, val background: Long?, val glass: Boolean,
                     val centered: Boolean, val expand: Boolean, val glow: Long?) : UiNode
    data class Text(val value: UiText, val size: Int, val color: Long?, val bold: Boolean) : UiNode
    data class Button(val label: UiText, val action: UiAction, val style: UiButtonStyle) : UiNode
    data class ListRows(val source: UiSource, val row: UiNode, val offset: Int, val limit: Int?) : UiNode
    data class Search(val label: String) : UiNode
    data class Seek(val arc: Boolean) : UiNode
    data class Artwork(val size: Int, val radius: Int, val player: Boolean) : UiNode
    data class Image(val asset: String, val description: String?) : UiNode
}

internal data class UiPack(
    val id: String, val name: String, val version: String, val permissions: Set<String>,
    val screens: Map<UiRoute, UiNode.Group>, val assets: Map<String, ByteArray>
)

internal fun InputStream.readUiPackBytes(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        val count = read(buffer)
        if (count == -1) break
        require(output.size() + count <= limit) { "The extension exceeds its size limit." }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

internal object UiPackCodec {
    private val assetName = Regex("assets/[A-Za-z0-9_-]{1,48}\\.(png|jpg|jpeg)")
    private val identifier = Regex("[a-z][a-z0-9._-]{2,79}")

    fun decode(bytes: ByteArray): UiPack {
        require(bytes.size in 1..UI_PACK_LIMIT) { "The extension ZIP exceeds its size limit." }
        val assets = linkedMapOf<String, ByteArray>()
        var manifest: ByteArray? = null
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when {
                    entry.name == "manifest.json" && !entry.isDirectory && manifest == null ->
                        manifest = zip.readUiPackBytes(64 * 1024)
                    !entry.isDirectory && assetName.matches(entry.name) &&
                        assets.size < 4 && entry.name !in assets ->
                        assets[entry.name] = zip.readUiPackBytes(128 * 1024)
                    else -> invalid("Unexpected or duplicate file in the extension ZIP.")
                }
            }
        }
        val raw = manifest?.decodeToString(throwOnInvalidSequence = true)
            ?: invalid("The ZIP needs a manifest.json.")
        checkJsonDepth(raw)
        val tokenizer = JSONTokener(raw)
        val json = tokenizer.nextValue() as? JSONObject ?: invalid("Expected an extension manifest.")
        require(tokenizer.nextClean() == '\u0000') { "Unexpected content after the manifest." }
        json.only("apiVersion", "id", "name", "version", "permissions", "screens")
        require(json.opt("apiVersion") == 1) { "Unsupported UI pack version." }
        val id = json.text("id", 80)
        require(identifier.matches(id)) { "Invalid extension ID." }
        val requested = json.getJSONArray("permissions")
        require(requested.length() <= uiPackPermissions.size) { "Invalid extension permissions." }
        val permissions = (0 until requested.length()).map {
            requested.opt(it) as? String ?: invalid("Invalid extension permission.")
        }.toSet()
        require(permissions.size == requested.length() && permissions.all { it in uiPackPermissions }) {
            "Unknown or duplicate extension permission."
        }
        val manifestScreens = json.getJSONObject("screens")
        require(manifestScreens.length() in 1..UiRoute.entries.size) { "Supply at least one screen." }
        val parser = Parser(permissions, assets.keys)
        val screens = manifestScreens.keys().asSequence().associate { name ->
            val route = enumValue<UiRoute>(name)
            val screen = parser.node(manifestScreens.getJSONObject(name), 0, null) as? UiNode.Group
                ?: invalid("Start each screen with a column.")
            require(!screen.horizontal) { "Start each screen with a column." }
            route to screen
        }
        return UiPack(id, json.text("name", 60), json.text("version", 24), permissions, screens, assets)
    }

    private class Parser(private val permissions: Set<String>, private val assets: Set<String>) {
        private var count = 0
        private var lists = 0
        fun node(json: JSONObject, depth: Int, source: UiSource?): UiNode {
            require(depth <= 8 && ++count <= 180) { "The extension layout is too large." }
            return when (val type = json.text("type", 16)) {
                "column", "row" -> {
                    json.only("type", "children", "gap", "padding", "background", "glass", "centered", "expand", "glow")
                    val children = json.getJSONArray("children")
                    require(children.length() <= 24) { "Too many items in one layout." }
                    UiNode.Group(type == "row", (0 until children.length()).map {
                        node(children.getJSONObject(it), depth + 1, source)
                    }, json.number("gap", 0, 0..48), json.number("padding", 0, 0..48), json.color("background"), json.flag("glass"),
                        json.flag("centered"), json.flag("expand"), json.color("glow"))
                }
                "text" -> {
                    json.only("type", "value", "size", "color", "bold")
                    UiNode.Text(textValue(json.get("value"), source), json.number("size", 16, 10..56), json.color("color"), json.flag("bold"))
                }
                "button" -> {
                    json.only("type", "label", "action", "style")
                    val action = enumValue<UiAction>(json.text("action", 30))
                    when (action) {
                        UiAction.OPEN, UiAction.PLAY -> {
                            require(source != null && source != UiSource.QUALITIES) { "Music actions need a music row." }
                            permit("playback")
                        }
                        UiAction.CHOOSEQUALITY -> {
                            require(source == UiSource.QUALITIES) { "Choose quality from an available quality row." }
                            permit("quality")
                        }
                        UiAction.TOGGLE, UiAction.NEXT, UiAction.PREVIOUS, UiAction.SHUFFLE,
                        UiAction.REPEAT, UiAction.LIKE -> permit("playback")
                        else -> Unit
                    }
                    UiNode.Button(textValue(json.get("label"), source), action,
                        if (json.has("style")) enumValue<UiButtonStyle>(json.text("style", 12)) else UiButtonStyle.DEFAULT)
                }
                "list" -> {
                    json.only("type", "source", "row", "offset", "limit")
                    require(depth == 1 && source == null && ++lists <= 16) { "Use lists directly inside a screen column." }
                    val data = enumValue<UiSource>(json.text("source", 20))
                    permit(if (data == UiSource.QUALITIES) "quality" else data.name.lowercase())
                    UiNode.ListRows(data, node(json.getJSONObject("row"), depth + 1, data),
                        json.number("offset", 0, 0..500),
                        if (json.has("limit")) json.number("limit", 1, 1..500) else null)
                }
                "search" -> {
                    json.only("type", "label")
                    permit("search")
                    require(source == null) { "Place search outside a data row." }
                    UiNode.Search(if (json.has("label")) json.text("label", 48) else "Search")
                }
                "seek" -> {
                    json.only("type", "arc")
                    permit("playback")
                    require(source == null) { "Place the seek bar outside a data row." }
                    UiNode.Seek(json.flag("arc"))
                }
                "artwork" -> {
                    json.only("type", "size", "radius")
                    if (source == null) permit("playback")
                    require(source != UiSource.QUALITIES) { "Artwork requires a music row or active playback." }
                    UiNode.Artwork(json.number("size", 48, 32..360), json.number("radius", 12, 0..48), source == null)
                }
                "image" -> {
                    json.only("type", "asset", "description")
                    val asset = json.text("asset", 80)
                    require(asset in assets) { "The referenced image is missing." }
                    UiNode.Image(asset, if (json.has("description")) json.text("description", 160) else null)
                }
                else -> invalid("Unsupported UI component.")
            }
        }

        private fun permit(permission: String) {
            require(permission in permissions) { "The extension must request the $permission permission." }
        }

        private fun textValue(value: Any, source: UiSource?): UiText = when (value) {
            is String -> UiText.Literal(checkText(value, 300))
            is JSONObject -> {
                value.only("bind")
                val binding = enumValue<UiBinding>(value.text("bind", 32))
                when (binding) {
                    UiBinding.TITLE, UiBinding.ARTIST, UiBinding.SECTION ->
                        require(source != null) { "A row binding needs a data list." }
                    UiBinding.STATUS -> permit("search")
                    UiBinding.PLAYBACKTITLE, UiBinding.PLAYBACKARTIST, UiBinding.PLAYPAUSE -> permit("playback")
                }
                UiText.Binding(binding)
            }
            else -> invalid("Invalid text binding.")
        }
    }

    private fun JSONObject.only(vararg names: String) {
        require(keys().asSequence().all { it in names }) { "Unsupported extension field." }
    }

    private fun JSONObject.text(name: String, limit: Int): String =
        checkText(opt(name) as? String ?: invalid("Missing $name."), limit)

    private fun checkText(value: String, limit: Int): String {
        require(value.isNotBlank() && value.length <= limit &&
            value.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }) {
            "Invalid extension text."
        }
        return value
    }

    private fun JSONObject.flag(name: String): Boolean =
        if (!has(name)) false else opt(name) as? Boolean ?: invalid("Use a Boolean for $name.")

    private fun JSONObject.number(name: String, fallback: Int, range: IntRange): Int {
        if (!has(name)) return fallback
        val value = opt(name) as? Int ?: invalid("Use an integer for $name.")
        require(value in range) { "$name is outside the supported range." }
        return value
    }

    private fun JSONObject.color(name: String): Long? {
        if (!has(name)) return null
        val raw = text(name, 7)
        require(raw.matches(Regex("#[0-9a-fA-F]{6}"))) { "Use #RRGGBB colors." }
        return 0xFF000000L or raw.drop(1).toLong(16)
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String): T =
        enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) }
            ?: invalid("Unsupported extension value.")

    private fun checkJsonDepth(raw: String) {
        var depth = 0
        var quoted = false
        var escaped = false
        for (char in raw) {
            if (quoted) {
                if (escaped) escaped = false
                else if (char == '\\') escaped = true
                else if (char == '"') quoted = false
            } else when (char) {
                '"' -> quoted = true
                '{', '[' -> { require(++depth <= 24) { "The manifest is nested too deeply." } }
                '}', ']' -> { require(--depth >= 0) { "Invalid manifest." } }
            }
        }
        require(depth == 0 && !quoted) { "Invalid manifest." }
    }

    private fun invalid(message: String): Nothing = throw IllegalArgumentException(message)
}
