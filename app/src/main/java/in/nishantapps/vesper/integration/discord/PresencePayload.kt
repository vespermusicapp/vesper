package `in`.nishantapps.vesper.integration.discord

import java.net.URI

/** Only public-facing metadata; an explicitly opted-in, allowlisted public thumbnail is optional. */
internal data class PresencePayload(val title: String, val artist: String, val startMs: Long, val endMs: Long, val artwork: String = "") {
    fun withOptions(artistVisible: Boolean, progressVisible: Boolean, publicArt: String?) = copy(
        artist = if (artistVisible) artist else "", startMs = if (progressVisible) startMs else 0L,
        endMs = if (progressVisible) endMs else 0L, artwork = publicArt.orEmpty())
    companion object {
        fun create(title: String?, artist: String?, position: Long, duration: Long, speed: Float, now: Long): PresencePayload? {
            fun clean(value: String?) = value.orEmpty().replace(Regex("[\\p{Cc}]"), " ").trim()
                .let { it.substring(0, it.offsetByCodePoints(0, minOf(128, it.codePointCount(0, it.length)))) }
            val name = clean(title)
            if (name.isEmpty()) return null
            if (duration <= 0 || position < 0 || position >= duration || !speed.isFinite() || speed <= 0f) {
                return PresencePayload(name, clean(artist), 0, 0)
            }
            val start = now - (position / speed.toDouble()).toLong()
            val end = now + ((duration - position) / speed.toDouble()).toLong()
            return PresencePayload(name, clean(artist), start.coerceAtLeast(0), end)
        }
    }
}

/** Do not forward a local URI, personal/signed URL, arbitrary host, or private playlist art. */
internal fun publicDiscordArtwork(mediaId: String?, raw: String?): String? {
    if (mediaId?.matches(Regex("yt-track-[A-Za-z0-9_-]{11}")) != true || raw.isNullOrBlank() || raw.length > 2048) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 || uri.rawQuery != null || uri.rawFragment != null) return null
    val path = uri.rawPath.orEmpty()
    val valid = when (uri.host) {
        "i.ytimg.com" -> path.matches(Regex("/vi(?:_webp)?/[A-Za-z0-9_-]{11}/[A-Za-z0-9_-]+\\.(?:jpg|webp|png)"))
        "lh3.googleusercontent.com", "yt3.ggpht.com" -> path.matches(Regex("/[A-Za-z0-9_-]{12,}(?:=[A-Za-z0-9_-]+)?"))
        else -> false
    }
    return raw.takeIf { valid }
}
