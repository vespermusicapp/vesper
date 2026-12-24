package `in`.nishantapps.vesper.data.local

import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import `in`.nishantapps.vesper.core.model.*
import org.json.JSONArray

/** Device and car clients use the same persisted import/download catalog. */
internal fun readStoredLocalRecords(prefs:SharedPreferences):List<Record> = runCatching {
    val a=JSONArray(prefs.getString("local","[]"))
    (0 until a.length()).mapNotNull { i ->
        runCatching {
            val o=a.getJSONObject(i)
            val id=o.getString("id")
            val title=o.getString("title")
            val c=o.getJSONArray("colors")
            Record(id,title,o.getString("artist"),Source.LOCAL,"Local audio",
                artUri=o.optString("art").ifBlank { null },
                tracks=listOf(Track(title,o.getInt("seconds"),o.getString("uri"),id,artist=o.getString("artist"))),
                colors=(0 until c.length()).map { Color(c.getInt(it)) })
        }.getOrNull()
    }
}.getOrDefault(emptyList())
