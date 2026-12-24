package `in`.nishantapps.vesper.data.catalog

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import `in`.nishantapps.vesper.data.artwork.normalizedArtworkUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/** A tiny difference hash plus coarse color signature. No pixels or image URLs are persisted. */
internal data class ArtworkSignature(val hash: Long, val red: Int, val green: Int, val blue: Int)

internal fun artworkSignature(pixels: IntArray): ArtworkSignature {
    require(pixels.size == 72)
    fun gray(c: Int) = (77 * ((c ushr 16) and 255) + 150 * ((c ushr 8) and 255) + 29 * (c and 255)) ushr 8
    var hash = 0L
    for (y in 0 until 8) for (x in 0 until 8) {
        if (gray(pixels[y*9+x]) > gray(pixels[y*9+x+1])) hash = hash or (1L shl (y*8+x))
    }
    return ArtworkSignature(hash, pixels.sumOf { (it ushr 16) and 255 }/72,
        pixels.sumOf { (it ushr 8) and 255 }/72, pixels.sumOf { it and 255 }/72)
}

internal fun similarArtwork(a: ArtworkSignature, b: ArtworkSignature): Boolean =
    java.lang.Long.bitCount(a.hash xor b.hash) <= 6 &&
        abs(a.red-b.red)+abs(a.green-b.green)+abs(a.blue-b.blue) <= 48

private fun signature(bitmap: Bitmap, crop: Boolean): ArtworkSignature {
    val side = minOf(bitmap.width, bitmap.height)
    val region = if (crop) Bitmap.createBitmap(bitmap,(bitmap.width-side)/2,(bitmap.height-side)/2,side,side) else bitmap
    val tiny = Bitmap.createScaledBitmap(region,9,8,true)
    return try {
        val pixels = IntArray(72)
        tiny.getPixels(pixels,0,9,0,0,9,8)
        artworkSignature(pixels)
    } finally {
        if (tiny !== region) tiny.recycle()
        if (region !== bitmap) region.recycle()
    }
}

/** Small anonymous image-only probes. Never fetch arbitrary hosts, follow redirects, or use login headers. */
private fun readSignatures(raw: String?): List<ArtworkSignature> {
    val url = normalizedArtworkUrl(raw) ?: return emptyList()
    val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return emptyList()
    return try {
        connection.connectTimeout = 1200
        connection.readTimeout = 1200
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "image/*")
        if (connection.responseCode != 200 || connection.contentType?.startsWith("image/",true) != true)
            return emptyList()
        val maxBytes = 384 * 1024
        if (connection.contentLength > maxBytes) return emptyList()
        val deadline = System.nanoTime() + 1_800_000_000L
        val bytes = connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                if (System.nanoTime() > deadline) return emptyList()
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size()+count > maxBytes) return emptyList()
                output.write(buffer,0,count)
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return emptyList()
        val sample = (maxOf(bounds.outWidth,bounds.outHeight)/128).coerceAtLeast(1)
        val bitmap = BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply { inSampleSize=sample })
            ?: return emptyList()
        try { listOf(signature(bitmap,false),signature(bitmap,true)) } finally { bitmap.recycle() }
    } catch (_: Exception) { emptyList() } finally { connection.disconnect() }
}

/** Only shortlist thumbnails, concurrently; an unavailable image is neutral. */
internal suspend fun coverLikeVideoIds(song: MusicVideoQuery, shortlist: List<VideoCandidate>): Set<String> =
    withContext(Dispatchers.IO) {
        if (song.artworkUri.isNullOrBlank()) return@withContext emptySet()
        coroutineScope {
            val reference = async { readSignatures(song.artworkUri) }
            val comparisons = shortlist.take(4).map { video ->
                async {
                    val signatures = readSignatures(video.thumbnailUri)
                    val originals = reference.await()
                    video.id.takeIf { originals.any { a -> signatures.any { b -> similarArtwork(a,b) } } }
                }
            }
            comparisons.mapNotNull { it.await() }.toSet()
        }
    }
