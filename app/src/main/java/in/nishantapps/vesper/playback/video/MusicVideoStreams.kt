package `in`.nishantapps.vesper.playback.video

import com.metrolist.innertubex.models.YouTubeClient
import `in`.nishantapps.vesper.playback.isAllowedHlsUrl
import `in`.nishantapps.vesper.playback.isAllowedMediaUrl
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

/** This video cannot be played; another match for the same song may still work. */
internal class MusicVideoUnavailable(message: String) : IOException(message)

/** Returns ordinary, unciphered video URLs without an account. Needs visitor data on every request. */
internal val VisionOsPlayer = YouTubeClient.IOS.copy(
    clientName = "VISIONOS",
    clientVersion = "1.02",
    clientId = "101",
    userAgent = "com.google.visionos.youtube/1.02(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; GB)",
    osName = "visionOS",
    osVersion = "25.6.0.23O471",
    deviceMake = "Apple",
    deviceModel = "RealityDevice14,1"
)

internal data class ByteSpan(val start: Long, val end: Long) {
    override fun toString() = "$start-$end"
}

internal data class MusicVideoFormat(
    val itag: Int, val url: String, val mimeType: String, val codecs: String, val bitrate: Long,
    val initialization: ByteSpan, val index: ByteSpan,
    val width: Int = 0, val height: Int = 0, val frameRate: Int = 0
) {
    val isVideo get() = mimeType.startsWith("video/")
    // Signed URLs must not reach logs.
    override fun toString() = "MusicVideoFormat(itag=$itag)"
}

internal data class MusicVideoStreams(
    val videoId: String, val durationMs: Long, val formats: List<MusicVideoFormat>, val hlsUrl: String?
) {
    override fun toString() = "MusicVideoStreams(formats=${formats.size}, hls=${hlsUrl != null})"
}

private val quotedCodecs = Regex("codecs=\"([^\"]+)\"")

internal fun parseMusicVideoStreams(videoId: String, player: JSONObject): MusicVideoStreams {
    val data = player.optJSONObject("streamingData") ?: throw MusicVideoUnavailable("This video has no playable streams.")
    val rows = data.optJSONArray("adaptiveFormats")
    val formats = mutableListOf<MusicVideoFormat>()
    var longestMs = 0L
    for (i in 0 until (rows?.length() ?: 0)) {
        val row = rows?.optJSONObject(i) ?: continue
        val mime = row.optString("mimeType")
        val url = row.optString("url")
        val codecs = quotedCodecs.find(mime)?.groupValues?.get(1)
        val initialization = row.span("initRange")
        val index = row.span("indexRange")
        // Skip loudness-compressed copies and dubbed audio tracks.
        val alternate = row.optBoolean("isDrc") || row.optJSONObject("audioTrack")?.optBoolean("audioIsDefault") == false
        if (codecs == null || initialization == null || index == null || alternate || !isAllowedMediaUrl(url)) continue
        longestMs = maxOf(longestMs, row.optLong("approxDurationMs"))
        formats += MusicVideoFormat(row.optInt("itag"), url, mime.substringBefore(';').trim().lowercase(Locale.ROOT), codecs,
            row.optLong("bitrate").coerceAtLeast(1L), initialization, index,
            row.optInt("width"), row.optInt("height"), row.optInt("fps"))
    }
    val durationMs = longestMs.takeIf { it > 0 }
        ?: ((player.optJSONObject("videoDetails")?.optLong("lengthSeconds") ?: 0L) * 1000L)
    val streams = MusicVideoStreams(videoId, durationMs, formats.distinctBy { it.itag },
        data.optString("hlsManifestUrl").takeIf(::isAllowedHlsUrl))
    if (streams.dashManifest() == null && streams.hlsUrl == null)
        throw MusicVideoUnavailable("This video has no playable streams.")
    return streams
}

private fun JSONObject.span(key: String): ByteSpan? {
    val value = optJSONObject(key) ?: return null
    val span = ByteSpan(value.optLong("start", -1L), value.optLong("end", -1L))
    return span.takeIf { it.start >= 0 && it.end > it.start }
}

/**
 * YouTube lists separate audio and video files but no manifest. Describe them as one static DASH
 * presentation: the player then keeps both in sync, adapts quality, and reads small byte ranges.
 */
internal fun MusicVideoStreams.dashManifest(): String? {
    if (durationMs <= 0 || formats.none { it.isVideo } || formats.all { it.isVideo }) return null
    return buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\"")
        append(" type=\"static\" minBufferTime=\"PT1.5S\" mediaPresentationDuration=\"").append(seconds(durationMs)).append("\">\n<Period>\n")
        formats.groupBy { it.mimeType }.entries.forEachIndexed { id, (mime, group) ->
            append("<AdaptationSet id=\"").append(id).append("\" mimeType=\"").append(escape(mime)).append("\" subsegmentAlignment=\"true\">\n")
            for (format in group.sortedBy { it.bitrate }) {
                append("<Representation id=\"").append(format.itag).append("\" codecs=\"").append(escape(format.codecs))
                append("\" bandwidth=\"").append(format.bitrate).append('"')
                if (format.width > 0 && format.height > 0)
                    append(" width=\"").append(format.width).append("\" height=\"").append(format.height).append('"')
                if (format.frameRate > 0) append(" frameRate=\"").append(format.frameRate).append('"')
                append(">\n<BaseURL>").append(escape(format.url)).append("</BaseURL>\n")
                append("<SegmentBase indexRange=\"").append(format.index).append("\"><Initialization range=\"")
                append(format.initialization).append("\"/></SegmentBase>\n</Representation>\n")
            }
            append("</AdaptationSet>\n")
        }
        append("</Period>\n</MPD>\n")
    }
}

private fun seconds(ms: Long) = "PT" + ms / 1000 + "." + (ms % 1000).toString().padStart(3, '0') + "S"
private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/**
 * Where to continue after switching between song and video. Similar lengths share a timeline closely
 * enough to keep the place; otherwise an added intro or scene makes the position meaningless.
 */
internal fun musicVideoHandoff(positionMs: Long, fromDurationMs: Long, toDurationMs: Long): Long? {
    if (fromDurationMs <= 0 || toDurationMs <= 0 || abs(fromDurationMs - toDurationMs) > 10_000L) return null
    return positionMs.coerceIn(0L, (toDurationMs - 1000L).coerceAtLeast(0L))
}
