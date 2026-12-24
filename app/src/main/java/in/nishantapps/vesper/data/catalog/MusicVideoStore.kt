package `in`.nishantapps.vesper.data.catalog

import android.content.Context
import org.json.JSONObject

private const val MAX_LINKS = 500

/** Keeps only fingerprint-verified IDs. Legacy playable-only links are deliberately not trusted. */
internal class MusicVideoStore(context: Context) {
    private val prefs = context.getSharedPreferences("music_videos", Context.MODE_PRIVATE)
    private val links by lazy { decodeMusicVideoLinks(prefs.getString("verified_links_v1", null)) }

    @Synchronized fun videoId(trackId: String): String? = links[trackId]
    @Synchronized fun remember(trackId: String, videoId: String) {
        if (links[trackId] == videoId) return
        links.remove(trackId)
        links[trackId] = videoId
        while (links.size > MAX_LINKS) links.remove(links.keys.first())
        prefs.edit().putString("verified_links_v1", encodeMusicVideoLinks(links)).apply()
    }
}

internal fun encodeMusicVideoLinks(links: Map<String, String>): String =
    links.entries.joinToString("\n") { (track, video) -> JSONObject().put("t", track).put("v", video).toString() }

internal fun decodeMusicVideoLinks(text: String?): LinkedHashMap<String, String> {
    val links = LinkedHashMap<String, String>()
    text?.lineSequence()?.filter { it.isNotBlank() }?.forEach { line ->
        val entry = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
        val track = entry.optString("t")
        val video = entry.optString("v")
        if (track.isNotEmpty() && video.matches(Regex("[A-Za-z0-9_-]{11}"))) links[track] = video
    }
    return links
}
