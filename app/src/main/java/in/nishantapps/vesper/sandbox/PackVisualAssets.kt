package `in`.nishantapps.vesper.sandbox

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import vesper.core.PackStoragePolicy
import vesper.core.PackStoragePort
import vesper.core.UiArchive
import vesper.core.SvgIconParser
import java.io.File

/** All resources decoded by the trusted renderer, only from the already digest-verified archive. */
internal class PackVisualAssets private constructor(
    val images: Map<String, ImageBitmap>,
    val fonts: Map<String, FontFamily>,
    val vectors: Map<String, PackVectorIcon>,
    private val tempDirectory: File?
) : AutoCloseable {
    override fun close() { tempDirectory?.deleteRecursively() }

    companion object {
        val EMPTY = PackVisualAssets(emptyMap(), emptyMap(), emptyMap(), null)
        // Single activated modern pack. Never extract arbitrary archive paths.
        fun prepare(context: Context, archive: UiArchive.Content): PackVisualAssets {
            val images = linkedMapOf<String, ImageBitmap>()
            val fonts = linkedMapOf<String, FontFamily>()
            val vectors = linkedMapOf<String, PackVectorIcon>()
            val base = File(context.cacheDir, "sdk-pack-fonts")
            check(base.isDirectory || base.mkdirs())
            // Core closes the previous pack before preparing a new one; remove crash leftovers.
            base.listFiles()?.filter { it.name.startsWith("session-") &&
                System.currentTimeMillis() - it.lastModified() > 7L * 24 * 60 * 60 * 1000 }?.forEach { it.deleteRecursively() }
            val temp = File.createTempFile("session-", ".tmp", base)
            check(temp.delete() && temp.mkdir())
            var pixels = 0L
            var vectorPaths = 0
            var vectorCommands = 0
            try {
                archive.assets.forEach { (path, bytes) ->
                    if (UiArchive.image(path)) {
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        val expected = when (path.substringAfterLast('.')) {
                            "png" -> "image/png"
                            "webp" -> "image/webp"
                            else -> "image/jpeg"
                        }
                        require(options.outMimeType == expected && options.outWidth in 1..1024 && options.outHeight in 1..1024)
                        pixels += options.outWidth.toLong() * options.outHeight
                        require(pixels <= 8_000_000L && images.size < 64)
                        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                            BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }))
                        require(bitmap.width == options.outWidth && bitmap.height == options.outHeight)
                        images[path] = bitmap.asImageBitmap()
                    } else if (UiArchive.icon(path)) {
                        require(vectors.size < 64)
                        val vector = SvgIconParser.parse(bytes)
                        vectorPaths += vector.shapes.size
                        vectorCommands += vector.commandCount
                        require(vectorPaths <= 512 && vectorCommands <= 8192)
                        vectors[path] = PackVectorIcon.prepare(vector)
                    } else {
                        require(UiArchive.font(path) && bytes.size >= 12 && fonts.size < 16)
                        val magic = bytes.copyOfRange(0, 4)
                        require(magic.contentEquals(byteArrayOf(0, 1, 0, 0)) || magic.contentEquals("OTTO".encodeToByteArray()))
                        val file = File.createTempFile("font-", "." + path.substringAfterLast('.'), temp)
                        file.writeBytes(bytes)
                        Typeface.createFromFile(file) // reject malformed fonts before composition
                        fonts[path] = FontFamily(Font(file, FontWeight.Normal))
                    }
                }
                return PackVisualAssets(images.toMap(), fonts.toMap(), vectors.toMap(), temp)
            } catch (error: Throwable) {
                temp.deleteRecursively()
                throw error
            }
        }
    }
}

private fun storageName(name: String): String {
    require(name in sdkUiPacks && name in catalog)
    return "sdk-pack-data-" + catalog.getValue(name)
}

/** Each exact digest has its own bounded, non-exported preferences. No paths reach the pack. */
internal fun openPackStorage(context: Context, name: String): PackStoragePort {
    val prefs = context.getSharedPreferences(storageName(name), Context.MODE_PRIVATE)
    return object : PackStoragePort {
        override fun snapshot(): Map<String, String> = PackStoragePolicy.checked(
            prefs.all.mapValues { (_, value) -> value as String })
        override fun replace(values: Map<String, String>): Boolean {
            require(PackStoragePolicy.valid(values))
            val edit = prefs.edit().clear()
            values.forEach { (key, value) -> edit.putString(key, value) }
            edit.apply()
            return true
        }
    }
}
internal fun clearPackStorage(context: Context, name: String) {
    if (name in sdkUiPacks) context.deleteSharedPreferences(storageName(name))
}
