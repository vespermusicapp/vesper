package `in`.nishantapps.vesper.integration.discord

/** Only public-facing metadata; never send media IDs, URLs, files or account data. */
internal data class PresencePayload(val title: String, val artist: String, val startMs: Long, val endMs: Long) {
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
