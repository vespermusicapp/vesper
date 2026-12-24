package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.core.model.FeatureFlags
import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

internal val executableScreens = setOf("home", "search", "library", "player")
internal val executablePermissions = linkedMapOf(
    "playback.read" to "Current song, progress, sound quality and queue metadata",
    "playback.control" to "Play/pause, seek, skip, like and edit the queue",
    "library.read" to "Home recommendations and local library metadata",
    "library.control" to "Open and play visible library entries",
    "search" to "Search music using Vesper",
    "navigation" to "Navigate to Vesper screens",
    "player.panels" to "Open built-in player panels and song actions"
)

internal data class ExecutableManifest(
    val id: String, val name: String, val version: String,
    val screens: Set<String>, val permissions: Set<String>
) {
    fun json() = JSONObject().put("apiVersion", 2).put("id", id).put("name", name)
        .put("version", version).put("screens", JSONArray(screens.toList()))
        .put("permissions", JSONArray(permissions.toList()))
}

internal data class ExecutableExtension(val manifest: ExecutableManifest, val bundle: String, val enabled: Boolean = false)

internal object ExecutableCodec {
    const val MAX_PACKAGE = 1024 * 1024
    const val MAX_MANIFEST = 8 * 1024
    const val MAX_INSTALLED = 8
    private val idPattern = Regex("[a-z][a-z0-9._-]{2,79}")
    fun readBounded(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            require(out.size() + n <= limit) { "Extension exceeds size limit." }
            out.write(buf, 0, n)
        }
    }
    fun manifest(raw: String): ExecutableManifest {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_MANIFEST)
        // Bound depth before parsing untrusted JSON.
        val o = boundedObject(raw, 6)
        require(o.keys().asSequence().all { it in setOf("apiVersion","id","name","version","screens","permissions") })
        require(o.opt("apiVersion") is Number && o.optDouble("apiVersion") == 2.0)
        fun text(key: String, max: Int): String = (o.opt(key) as? String)
            ?.takeIf { it.isNotBlank() && it.length <= max && it.none { c -> c.isISOControl() || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069' } }
            ?: error("Invalid manifest field: $key")
        fun entries(key: String, allowed: Set<String>): Set<String> {
            val a = o.optJSONArray(key) ?: error("Missing $key")
            require(a.length() <= allowed.size)
            val values = (0 until a.length()).map { a.opt(it) as? String ?: error("Invalid $key") }
            require(values.all { it in allowed } && values.distinct().size == values.size)
            return values.toSet()
        }
        val id = text("id",80).also { require(idPattern.matches(it)) }
        val screens = entries("screens", executableScreens).also { require(it.isNotEmpty()) }
        return ExecutableManifest(id, text("name",60), text("version",24), screens, entries("permissions", executablePermissions.keys))
    }
    fun unpack(input: InputStream): ExecutableExtension {
        val compressed = readBounded(input, MAX_PACKAGE)
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(compressed.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                require(!e.isDirectory && e.name in setOf("manifest.json", "bundle.js") && e.name !in entries)
                entries[e.name] = readBounded(zip, if (e.name == "manifest.json") MAX_MANIFEST else ExtensionRuntime.MAX_SCRIPT_BYTES - 32)
                zip.closeEntry()
            }
        }
        require(entries.size == 2)
        val bundle = entries.getValue("bundle.js").toString(Charsets.UTF_8)
        require(bundle.isNotBlank())
        return ExecutableExtension(manifest(entries.getValue("manifest.json").toString(Charsets.UTF_8)), bundle)
    }
    fun encode(items: List<ExecutableExtension>) = JSONArray().apply {
        items.forEach { put(JSONObject().put("manifest",it.manifest.json()).put("bundle",it.bundle).put("enabled",it.enabled)) }
    }.toString()
    fun decode(raw: String): List<ExecutableExtension> {
        require(raw.length <= MAX_INSTALLED * (ExtensionRuntime.MAX_SCRIPT_BYTES * 6 + MAX_MANIFEST + 100))
        // Registry is app-private, but still bounded and validated on load.
        val a = JSONArray(raw)
        require(a.length() <= MAX_INSTALLED)
        val items = (0 until a.length()).map {
            val row = a.getJSONObject(it)
            val bundle = row.getString("bundle")
            require(bundle.isNotBlank() && bundle.toByteArray(Charsets.UTF_8).size <= ExtensionRuntime.MAX_SCRIPT_BYTES - 32)
            ExecutableExtension(manifest(row.getJSONObject("manifest").toString()), bundle, row.optBoolean("enabled", false))
        }
        require(items.map { it.manifest.id }.distinct().size == items.size)
        return items
    }
}
internal fun boundedObject(raw: String, maxDepth: Int): JSONObject {
    var depth = 0; var quoted = false; var escaped = false
    for (c in raw) {
        if (quoted) {
            if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
        } else when (c) {
            '"' -> quoted = true
            '\'', '#' -> error("JSON double quotes required")
            '{','[' -> { depth++; require(depth <= maxDepth) }
            '}',']' -> { depth--; require(depth >= 0) }
        }
    }
    require(depth == 0 && !quoted && !escaped)
    val tokener = JSONTokener(raw)
    val obj = tokener.nextValue() as? JSONObject ?: error("Object required")
    require(tokener.nextClean() == '\u0000')
    return obj
}

internal object ExecutableStore {
    private val mutex = Mutex()
    private var loaded = false
    private val mutableItems = MutableStateFlow<List<ExecutableExtension>>(emptyList())
    val items = mutableItems.asStateFlow()
    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "executable_extensions_v2.json"))
    private fun load(context: Context) {
        if (loaded) return
        val f = file(context)
        if (f.baseFile.exists()) mutableItems.value = runCatching {
            f.openRead().use { ExecutableCodec.decode(ExecutableCodec.readBounded(it,
                ExecutableCodec.MAX_INSTALLED * (ExtensionRuntime.MAX_SCRIPT_BYTES * 6 + ExecutableCodec.MAX_MANIFEST + 100)).toString(Charsets.UTF_8)) }
        }.getOrDefault(emptyList())
        loaded = true
    }
    suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
        if (!FeatureFlags.EXTENSIONS) return@withContext
        mutex.withLock { load(context) }
    }
    suspend fun preview(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        requireExtensionsEnabled()
        require(uri.scheme == "content")
        context.contentResolver.openInputStream(uri)?.use(ExecutableCodec::unpack) ?: error("Cannot open extension")
    }
    suspend fun example(context: Context) = withContext(Dispatchers.IO) {
        requireExtensionsEnabled()
        context.assets.open("extensions/native-player.vext").use(ExecutableCodec::unpack)
    }
    suspend fun petal(context: Context) = withContext(Dispatchers.IO) {
        requireExtensionsEnabled()
        context.assets.open("extensions/petal.vext").use(ExecutableCodec::unpack)
    }
    private suspend fun change(context: Context, transform: (List<ExecutableExtension>) -> List<ExecutableExtension>) = withContext(Dispatchers.IO) {
        requireExtensionsEnabled()
        mutex.withLock {
            load(context)
            val next = transform(mutableItems.value)
            require(next.size <= ExecutableCodec.MAX_INSTALLED)
            if (next == mutableItems.value) return@withLock
            val f = file(context)
            val out = f.startWrite()
            try { out.write(ExecutableCodec.encode(next).toByteArray(Charsets.UTF_8)); f.finishWrite(out) }
            catch (e: Exception) { f.failWrite(out); throw e }
            mutableItems.value = next
        }
    }
    suspend fun install(context: Context, item: ExecutableExtension) = change(context) { list ->
        require(list.none { it.manifest.id == item.manifest.id }) { "Remove the previous version first." }
        list + item.copy(enabled = false)
    }
    suspend fun enable(context: Context, id: String, enabled: Boolean) = change(context) { list ->
        list.map { if (it.manifest.id == id) it.copy(enabled = enabled) else it }
    }
    suspend fun remove(context: Context, id: String) = change(context) { list -> list.filterNot { it.manifest.id == id } }
    suspend fun disableAll(context: Context) = change(context) { list -> list.map { it.copy(enabled = false) } }
}
