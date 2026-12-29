package `in`.nishantapps.vesper.sandbox

import android.content.Context
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

private const val REV = "51db931fab5bc4a1ab04a878de878c648639990d"
private const val LIMIT = 64 * 1024
internal val catalog = mapOf(
    "Original" to "467ada9a209059ab21c96d82aa61ebb03b6dbab28ae0c9df45281c1b64a77002",
    "Orbit" to "425e5b321560c572a1da42906195940d1d2ca7553138fcee947d8eb9ee2c0f6e",
    "Paper" to "731980ecef55b4960dad0c23fa4d17816eac07dcdda1b9fd397f927f75af146c"
)

private fun InputStream.bounded(): ByteArray {
    val buffer = ByteArray(LIMIT + 1)
    var length = 0
    while (length <= LIMIT) {
        val count = read(buffer, length, buffer.size - length)
        if (count < 0) break
        require(count > 0)
        length += count
    }
    require(length in 1..LIMIT)
    return buffer.copyOf(length)
}

// Authenticate the whole archive before parsing. No extraction to filesystem paths.
internal fun verifiedDex(name: String, archive: ByteArray): ByteArray {
    require(archive.size in 1..LIMIT)
    val hash = MessageDigest.getInstance("SHA-256").digest(archive).joinToString("") { "%02x".format(it) }
    require(catalog.getValue(name) == hash)
    return ZipInputStream(archive.inputStream()).use { zip ->
        require(zip.nextEntry?.name == "classes.dex")
        val dex = zip.bounded()
        require(zip.nextEntry == null)
        dex
    }
}

internal fun packFile(context: Context, name: String): File {
    require(name in catalog)
    return File(context.noBackupFilesDir, "pack-$name.vesperui")
}

internal fun readPack(context: Context, name: String): ByteArray =
    packFile(context, name).inputStream().use { it.bounded() }.also { verifiedDex(name, it) }

internal fun importPack(context: Context, uri: android.net.Uri): String {
    require(uri.scheme == "content")
    val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { it.bounded() }
    val name = catalog.keys.firstOrNull { runCatching { verifiedDex(it, bytes) }.isSuccess }
    return requireNotNull(name).also { install(context, it, bytes) }
}

internal fun loadPack(context: Context, name: String, allowDownload: Boolean): ByteArray {
    require(name in catalog)
    if (!allowDownload) return readPack(context, name)
    runCatching { readPack(context, name) }.getOrNull()?.let { return it }
    val url = "https://raw.githubusercontent.com/vespermusicapp/vesper/$REV/ui-packs/dist/$name.vesperui"
    val connection = URL(url).openConnection() as HttpsURLConnection
    val bytes = try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        check(connection.responseCode == 200)
        connection.inputStream.use { it.bounded() }
    } finally {
        connection.disconnect()
    }
    install(context, name, bytes)
    return bytes
}

private fun install(context: Context, name: String, bytes: ByteArray) {
    verifiedDex(name, bytes)
    val target = packFile(context, name)
    val temp = File.createTempFile("pack-", ".tmp", context.noBackupFilesDir)
    try {
        temp.writeBytes(bytes)
        check(temp.renameTo(target))
    } finally {
        temp.delete()
    }
}
