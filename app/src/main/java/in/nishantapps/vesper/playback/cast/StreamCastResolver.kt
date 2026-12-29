package `in`.nishantapps.vesper.playback.cast

import android.os.SystemClock
import `in`.nishantapps.vesper.playback.AudioTransport
import `in`.nishantapps.vesper.playback.DirectAudioCache
import `in`.nishantapps.vesper.playback.DirectAudioProvider
import `in`.nishantapps.vesper.playback.RemoteAudioStream
import `in`.nishantapps.vesper.playback.isAllowedHlsUrl
import `in`.nishantapps.vesper.playback.isAllowedMediaUrl
import com.metrolist.innertubex.extraction.AudioQuality

/** A resolved streaming URL the receiver fetches on its own connection. */
internal data class CastableStream(
    val url: String,
    val mimeType: String,
    val transport: AudioTransport,
    val bitrateKbps: Int,
    val itag: Int?
)

/**
 * Receivers fetch media themselves, so only self-contained resources qualify.
 * DIRECT and RANGED are signed progressive media URLs; HLS is a manifest the
 * default receiver understands natively. SABR is a chunked session keyed by
 * cookies and per-request state, not a URL a receiver can open.
 */
internal fun castableStream(stream: RemoteAudioStream): CastableStream? = when (stream.transport) {
    AudioTransport.DIRECT, AudioTransport.RANGED ->
        if (isAllowedMediaUrl(stream.url)) CastableStream(
            stream.url,
            stream.mimeType?.substringBefore(';')?.trim()?.ifEmpty { null } ?: "audio/mp4",
            stream.transport, stream.bitrateKbps, stream.itag
        ) else null
    AudioTransport.HLS ->
        if (isAllowedHlsUrl(stream.url)) CastableStream(
            stream.url, "application/x-mpegurl", stream.transport, stream.bitrateKbps, stream.itag
        ) else null
    AudioTransport.SABR -> null
}

/**
 * Streaming-side resolver for the experimental Cast path. It shares the playback
 * session's provider so account context, signed-URL TTLs and safety checks match
 * native playback exactly. Signed URLs stay in memory only and expire through
 * the same TTL the player uses; a cast that outlives them surfaces a receiver
 * load error and clears, the same way an expired native stream does.
 */
internal object StreamCastResolver {
    @Volatile private var cache: DirectAudioCache? = null

    /** Called by PlaybackService when its audio provider is created. */
    fun bind(provider: DirectAudioProvider) {
        cache = DirectAudioCache(provider, SystemClock::elapsedRealtime)
    }

    fun unbind() {
        cache = null
    }

    /** Null means this track cannot be handed to a receiver as a plain URL. */
    fun resolve(videoId: String, quality: AudioQuality = AudioQuality.HIGH): CastableStream? {
        val active = cache ?: return null
        return try {
            castableStream(active.resolve(videoId, quality))
        } catch (_: Exception) {
            null
        }
    }
}
