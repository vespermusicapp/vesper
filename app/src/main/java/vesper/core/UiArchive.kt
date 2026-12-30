package vesper.core

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** Parse only AFTER trusted host verifies the digest of the complete archive. */
object UiArchive {
    const val LEGACY_BYTES = 512 * 1024
    const val ARCHIVE_BYTES = 4 * 1024 * 1024
    const val DEX_BYTES = 4 * 1024 * 1024
    const val ASSET_BYTES = 2 * 1024 * 1024
    const val INFLATED_BYTES = 12 * 1024 * 1024
    const val MAX_ASSETS = 96
    private val imagePattern = Regex("assets/images/[A-Za-z0-9_.-]{1,96}\\.(png|jpg|jpeg|webp)")
    private val fontPattern = Regex("assets/fonts/[A-Za-z0-9_.-]{1,96}\\.(ttf|otf)")
    private val iconPattern = Regex("assets/icons/[A-Za-z0-9_.-]{1,96}\\.svg")
    fun icon(path: String) = iconPattern.matches(path) && safeName(path)
    fun image(path: String) = imagePattern.matches(path) && safeName(path)
    fun font(path: String) = fontPattern.matches(path) && safeName(path)
    private fun safeName(path: String) = path.split('/').all { it != "." && it != ".." && it.isNotBlank() }
    data class Content(val dex: ByteArray, val assets: Map<String, ByteArray>)

    fun read(input: InputStream, limit: Int): ByteArray {
        require(limit in 1..INFLATED_BYTES)
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream(minOf(limit, buffer.size))
        var count = 0
        while (true) {
            val n = input.read(buffer, 0, minOf(buffer.size, limit - count + 1))
            if (n < 0) break
            require(n > 0 && n <= limit - count)
            output.write(buffer, 0, n)
            count += n
        }
        require(count > 0)
        return output.toByteArray()
    }
    fun parse(bytes: ByteArray, modern: Boolean): Content {
        require(bytes.size in 1..(if (modern) ARCHIVE_BYTES else LEGACY_BYTES))
        return ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            val first = requireNotNull(zip.nextEntry)
            require(first.name == "classes.dex" && !first.isDirectory)
            val dex = read(zip, if (modern) DEX_BYTES else LEGACY_BYTES)
            if (modern) require(dex.size >= 8 && dex.copyOfRange(0, 4).contentEquals(byteArrayOf(100, 101, 120, 10)))
            var inflated = dex.size
            val assets = linkedMapOf<String, ByteArray>()
            while (true) {
                val entry = zip.nextEntry ?: break
                require(modern && !entry.isDirectory && assets.size < MAX_ASSETS)
                require((image(entry.name) || font(entry.name) || icon(entry.name)) && entry.name !in assets)
                val remaining = INFLATED_BYTES - inflated
                val limit = if (icon(entry.name)) SvgIconParser.MAX_BYTES else ASSET_BYTES
                val content = read(zip, minOf(limit, remaining))
                inflated += content.size
                assets[entry.name] = content
            }
            Content(dex, assets.toMap())
        }
    }
}
