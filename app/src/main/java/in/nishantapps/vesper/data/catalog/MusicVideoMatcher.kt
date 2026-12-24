package `in`.nishantapps.vesper.data.catalog

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10

/** The playing song, as far as it is needed to find its video. */
internal data class MusicVideoQuery(
    val trackId: String, val title: String, val artist: String, val durationMs: Long,
    val artworkUri: String? = null, val artistChannelIds: Set<String> = emptySet()
) {
    /** The YouTube upload behind a remote track; it is sometimes the official video itself. */
    val ownVideoId: String? = trackId.removePrefix("yt-track-").takeIf { it != trackId }
    private val searchTerms: List<String> get() = listOf(title,artist.takeUnless(::isUnknownArtist).orEmpty())
        .filter { it.isNotBlank() }
    val searchText: String get() = (searchTerms + "official (music video)").joinToString(" ")
    val alternateSearchText: String get() = (searchTerms + "(music video)").joinToString(" ")
}

internal data class VideoCandidate(
    val id: String, val title: String, val channel: String, val seconds: Int, val views: Long = 0L,
    val verified: Boolean = false, val officialArtist: Boolean = false,
    val thumbnailUri: String? = null, val channelId: String? = null
)

private val videoId = Regex("[A-Za-z0-9_-]{11}")

/** Read `videoRenderer` rows in result order. Live streams and premieres have no length and are skipped. */
internal fun parseVideoSearch(document: JSONObject): List<VideoCandidate> {
    val rows = mutableListOf<VideoCandidate>()
    fun visit(value: Any?) {
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) visit(value.opt(i))
            is JSONObject -> {
                val row = value.optJSONObject("videoRenderer")
                if (row != null) videoCandidate(row)?.let(rows::add)
                else for (key in value.keys()) visit(value.opt(key))
            }
        }
    }
    visit(document)
    return rows.distinctBy { it.id }
}

private fun videoCandidate(row: JSONObject): VideoCandidate? {
    fun text(key: String): String {
        val value = row.optJSONObject(key) ?: return ""
        value.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val runs = value.optJSONArray("runs") ?: return ""
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
    }
    val id = row.optString("videoId").takeIf(videoId::matches) ?: return null
    val seconds = clockSeconds(text("lengthText")) ?: return null
    val badges = row.optJSONArray("ownerBadges")?.toString().orEmpty()
    val official = "BADGE_STYLE_TYPE_VERIFIED_ARTIST" in badges
    val thumbnails = row.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
    val images = (0 until (thumbnails?.length() ?: 0)).mapNotNull { thumbnails?.optJSONObject(it) }
        .filter { it.optString("url").isNotBlank() }
    val thumbnail = (images.filter { it.optInt("width") in 1..480 }.maxByOrNull { it.optInt("width") }
        ?: images.minByOrNull { it.optInt("width") })?.optString("url")
    val channelId = row.optJSONObject("ownerText")?.optJSONArray("runs")?.optJSONObject(0)
        ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
        ?.takeIf { it.matches(Regex("UC[A-Za-z0-9_-]{22}")) }
    return VideoCandidate(id, text("title"), text("ownerText"), seconds,
        text("viewCountText").filter { it in '0'..'9' }.toLongOrNull() ?: 0L,
        official || "BADGE_STYLE_TYPE_VERIFIED" in badges, official, thumbnail, channelId)
}

internal fun clockSeconds(text: String): Int? {
    val parts = text.trim().split(':').map { it.toIntOrNull() ?: return null }
    if (parts.size !in 2..3 || parts.any { it < 0 }) return null
    return parts.fold(0) { total, part -> total * 60 + part }.takeIf { it > 0 }
}

/** Another rendition of the song, or not the song at all. */
private val otherRenditions = listOf(
    "live", "cover", "remix", "karaoke", "instrumental", "slowed", "sped up", "nightcore", "acoustic",
    "lofi", "lo fi", "reprise", "unplugged", "mashup", "parody", "acapella", "a cappella", "8d", "bass boosted"
)
private val otherContent = listOf(
    "mix", "reverb", "reaction", "tutorial", "making", "behind the scenes", "teaser", "trailer", "promo",
    "choreography", "performance", "perform", "performs", "concert", "hour", "hours", "loop", "shorts", "piano", "guitar",
    "interview", "singers", "review", "explained", "breakdown", "challenge", "award", "awards", "whatsapp status"
)
private val officialWords = listOf("official video", "official music video", "official full video",
    "music video", "full video", "video song", "m v", "mv")
private val stillPictureWords = listOf("lyric", "lyrics", "lyrical", "letra", "legendado", "sub", "subtitles",
    "subtitulado", "subtitulada", "traducida", "visualizer", "visualiser", "visuals", "audio", "animated", "animation")
private val languageWords = listOf("hindi", "telugu", "tamil", "kannada", "malayalam", "marathi", "punjabi",
    "bengali", "bangla", "gujarati", "bhojpuri", "english", "spanish", "french", "german", "japanese", "korean")

private val brackets = Regex("[(\\[][^)\\]]*[)\\]]")
private val featuring = Regex("(?i)\\b(feat|ft|featuring)\\b.*$")
private val releaseSuffix = Regex("(?i)\\s[-–]\\s(from|\\d{4} remaster|remaster|single|original motion|soundtrack|live|acoustic|remix)\\b.*$")
private val artistSeparator = Regex("(?i)\\s*(?:,|&|·|;|\\bfeat\\b\\.?|\\bft\\b\\.?|\\band\\b)\\s*")
private val latinMarks = Regex("([a-zA-Z])\\p{Mn}+")

/** Lowercase words only. Accents on Latin letters are dropped; Indic vowel signs carry meaning and stay. */
private fun words(text: String): String {
    val plain = Normalizer.normalize(
        latinMarks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "$1"), Normalizer.Form.NFC
    ).lowercase(Locale.ROOT)
    return buildString {
        plain.codePoints().forEach { point ->
            when (Character.getType(point).toByte()) {
                Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> appendCodePoint(point)
                else -> if (Character.isLetterOrDigit(point)) appendCodePoint(point) else append(' ')
            }
        }
    }.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
}

private fun String.hasPhrase(phrase: String) = " $phrase " in " $this "
private fun isUnknownArtist(artist: String) = words(artist).let { it.isEmpty() || it == "unknown" || it == "unknown artist" }

/** Null rejects the candidate; otherwise a higher score is a better match. */
internal fun musicVideoScore(song: MusicVideoQuery, video: VideoCandidate): Double? {
    // "- Topic" channels only carry album audio with a still cover.
    if (video.channel.trim().lowercase(Locale.ROOT).endsWith("- topic")) return null
    val songWords = words(song.title)
    val title = words(releaseSuffix.replace(featuring.replace(brackets.replace(song.title, " "), " "), " ")).ifEmpty { songWords }
    val found = words(video.title)
    if (title.isEmpty() || !found.hasPhrase(title)) return null
    if ((otherRenditions + otherContent).any { found.hasPhrase(it) && !songWords.hasPhrase(it) }) return null
    if (otherRenditions.any { songWords.hasPhrase(it) && !found.hasPhrase(it) }) return null

    val artists = if (isUnknownArtist(song.artist)) emptyList()
        else song.artist.split(artistSeparator).map(::words).filter { it.isNotEmpty() }
    val context = found + " " + words(video.channel)
    val joined = context.replace(" ", "")
    val channelIdMatch = video.channelId != null && video.channelId in song.artistChannelIds
    val artistFound = channelIdMatch || artists.any { context.hasPhrase(it) || (it.length > 4 && it.replace(" ", "") in joined) }
    // Film labels often name neither singer nor composer, so a verified channel may stand in for a distinctive title.
    if (!artistFound && !(video.verified && ' ' in title)) return null

    val expected = song.durationMs / 1000.0
    val ratio = if (expected > 0) video.seconds / expected else 1.0
    if (ratio < .6 || ratio > (if (video.officialArtist) 2.5 else 1.8)) return null

    // Album audio also appears on an artist's own channel, with a still cover, the bare title and the song's length.
    val bareTitle = found == title || found == songWords
    if (bareTitle && video.officialArtist && expected > 0 && abs(video.seconds - expected) <= 3) return null

    // An artist badge only counts for this song's artist; other musicians re-upload popular videos.
    val channel = words(video.channel)
    val ownChannel = channelIdMatch || (video.officialArtist && channel.isNotBlank() &&
        artists.any { channel.hasPhrase(it) || it.hasPhrase(channel) })
    // Popularity is only a tie breaker; it cannot outweigh a recording or artist match.
    var score = (log10(video.views.coerceAtLeast(1L).toDouble()) * .7).coerceAtMost(7.0)
    score += 20 // The normalized song title matched.
    if (artistFound) score += 30
    score += if (channelIdMatch) 58 else if (ownChannel) 46 else if (video.verified) 16 else 0
    if (officialWords.any(found::hasPhrase)) score += 25
    if (bareTitle || stillPictureWords.any { found.hasPhrase(it) && !songWords.hasPhrase(it) }) score -= 35
    if (languageWords.any { found.hasPhrase(it) && !songWords.hasPhrase(it) }) score -= 40
    if (video.id == song.ownVideoId && !bareTitle) score += 30
    if (expected > 0) score += when {
        abs(video.seconds - expected) <= 3 -> 18
        abs(video.seconds - expected) <= 12 -> 15
        ratio in .90..1.20 -> 11
        ratio in .8..1.4 -> 6
        ratio in .7..1.65 -> -3
        else -> -17
    }
    return score
}

private const val MINIMUM_SCORE = 40.0

/** Best match first. An empty list is better than playing an unrelated video. */
internal fun rankMusicVideos(song: MusicVideoQuery, results: List<VideoCandidate>,
    coverLikeIds: Set<String> = emptySet()): List<VideoCandidate> =
    results.distinctBy { it.id }.mapIndexedNotNull { position, video ->
        val score = musicVideoScore(song, video) ?: return@mapIndexedNotNull null
        if (score < MINIMUM_SCORE) return@mapIndexedNotNull null
        // A shared album image is a useful warning, never a reason to discard a genuine video.
        video to (score - position.coerceAtMost(12)*.35 - if (video.id in coverLikeIds) 18.0 else 0.0)
    }.sortedByDescending { it.second }.map { it.first }
