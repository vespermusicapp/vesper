package `in`.nishantapps.vesper.data.home

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.data.catalog.*

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

typealias HomeLayout = vesper.compose.model.SdkHomeLayout
internal val HomeLayout.labelRes: Int get() = when(this) {
    HomeLayout.AUTO -> R.string.ui_automatic
    HomeLayout.CAROUSEL -> R.string.ui_carousel
    HomeLayout.GRID -> R.string.ui_grid
    HomeLayout.LIST -> R.string.ui_song_rows
    HomeLayout.FEATURE -> R.string.ui_featured
    HomeLayout.VERTICAL -> R.string.ui_vertical_list
    HomeLayout.WIDE -> R.string.ui_wide_cards
}
internal val HomeLayout.label: String get() = appText(labelRes)

/** Automatic follows the shelf's supplied default, not a previous selection. */
internal fun resolveHomeLayout(section:YouTubeSection,requested:HomeLayout):HomeLayout =
    if(requested!=HomeLayout.AUTO)requested
    else if(section.layout!=HomeLayout.AUTO)section.layout
    else if(section.destinations.isNotEmpty() && section.records.isEmpty())HomeLayout.GRID
    else HomeLayout.CAROUSEL

/** Shared paging rules for the lazy rails and the saved viewport anchor. */
internal fun homeRailCount(layout:HomeLayout,count:Int,compact:Boolean):Int {
    val n=count.coerceAtLeast(0)
    return when(layout) {
        HomeLayout.LIST -> {val page=if(compact)5 else 4;(n+page-1)/page}
        HomeLayout.FEATURE -> (n-1).coerceAtLeast(0)
        else -> n
    }
}

internal fun YouTubeSection.homeKey(): String =
    if(title=="Speed Dial" && more?.browseId=="vesper-speed-dial") `in`.nishantapps.vesper.data.home.SPEED_DIAL_KEY
    else title.trim().lowercase(Locale.ROOT) + "|" + more?.browseId.orEmpty()

internal fun mergeHomeSections(old: List<YouTubeSection>, next: List<YouTubeSection>): List<YouTubeSection> {
    val result = linkedMapOf<String, YouTubeSection>()
    (old + next).forEach { section ->
        val key = section.homeKey()
        val existing = result[key]
        result[key] = if (existing == null) section else existing.copy(
            records = (existing.records + section.records).distinctBy { it.id },
            destinations = (existing.destinations + section.destinations).distinctBy { it.endpoint },
            subtitle = existing.subtitle.ifBlank { section.subtitle })
    }
    return result.values.toList()
}

/** Automatic refresh keeps the user's loaded shelf positions and updates matching metadata. */
internal fun refreshLoadedHome(old: YouTubePage, fresh: YouTubePage): YouTubePage {
    val records = (old.records + fresh.records).associateBy { it.id }
    val refreshed = fresh.sections.associateBy { it.homeKey() }
    val merged = mergeHomeSections(old.sections,fresh.sections).map { section ->
        val next=refreshed[section.homeKey()]
        section.copy(records=section.records.map { records[it.id] ?: it },
            subtitle=next?.subtitle?.ifBlank { section.subtitle } ?: section.subtitle,
            more=next?.more ?: section.more)
    }
    return YouTubePage(records.values.toList(),fresh.continuation,merged)
}

internal val DEFAULT_HIDDEN_HOME_WIDGETS=setOf(
    `in`.nishantapps.vesper.data.home.SPEED_DIAL_KEY,
    "recently played|vesper-recent-history",
    "made for you|vesper-daily-mixes",
    "mood sessions|"
)

internal data class HomePreferences(
    val order: List<String> = emptyList(),
    val hidden: Set<String> = DEFAULT_HIDDEN_HOME_WIDGETS,
    val layouts: Map<String, HomeLayout> = emptyMap(),
    val compact: Boolean = false,
    val showSubtitles: Boolean = true,
    val showPlayButtons: Boolean = true
) {
    fun ordered(keys: List<String>): List<String> = (order.filter { it in keys } + keys).distinct()

    fun move(keys: List<String>, key: String, delta: Int): HomePreferences {
        val active = ordered(keys).toMutableList()
        val index = active.indexOf(key)
        val target = index + delta
        if (index < 0 || target !in active.indices) return this
        java.util.Collections.swap(active, index, target)
        return copy(order = active + order.filter { it !in active })
    }

    fun moveVisible(keys: List<String>, key: String, delta: Int): HomePreferences {
        val all = ordered(keys).toMutableList()
        val visible = all.filterNot { it in hidden }
        val index = visible.indexOf(key)
        val target = index + delta
        if (index < 0 || target !in visible.indices) return this
        java.util.Collections.swap(all, all.indexOf(key), all.indexOf(visible[target]))
        return copy(order = all + order.filter { it !in all })
    }

    /** Insert a visible shelf at the target shelf's position, keeping hidden keys intact. */
    fun moveWidget(keys: List<String>, from: String, to: String): HomePreferences {
        val all = ordered(keys).toMutableList()
        if (from == to || from in hidden || to in hidden || from !in all || to !in all) return this
        val target = all.indexOf(to)
        all.remove(from)
        all.add(target, from)
        return copy(order = all + order.filter { it !in all })
    }

    fun addWidget(keys: List<String>, key: String, layout: HomeLayout): HomePreferences {
        if (key !in keys) return this
        return copy(hidden = hidden - key, layouts = layouts + (key to layout),
            order = ordered(keys).filterNot { it == key } + key + order.filter { it !in keys })
    }

    fun encode(): String = JSONObject().put("version", 2).put("order", JSONArray(order)).put("hidden", JSONArray(hidden.toList()))
        .put("layouts", JSONObject().apply { layouts.forEach { (key, value) -> put(key, value.name) } })
        .put("compact", compact).put("subtitles", showSubtitles).put("playButtons", showPlayButtons).toString()

    companion object {
        fun decode(raw: String?, legacyEnabled:Set<String> = emptySet()): HomePreferences = runCatching {
            val obj = JSONObject(raw ?: "{}")
            fun strings(key: String): List<String> {
                val a = obj.optJSONArray(key)
                return (0 until minOf(a?.length() ?: 0, 500)).mapNotNull { i -> a?.optString(i)?.takeIf { it.isNotBlank() && it.length < 1200 } }
            }
            val layouts = obj.optJSONObject("layouts") ?: JSONObject()
            val map = layouts.keys().asSequence().take(500).mapNotNull { key ->
                runCatching { key to HomeLayout.valueOf(layouts.optString(key)) }.getOrNull()
            }.toMap()
            val hidden=strings("hidden").toSet()
            // Older layouts did not distinguish a default-visible widget from
            // one explicitly added. The Add widgets action persisted a layout
            // choice (including AUTO); reordering alone also stored unrelated keys.
            val migrated=if(obj.optInt("version",1)<2)
                hidden+(DEFAULT_HIDDEN_HOME_WIDGETS-map.keys-legacyEnabled)
                else hidden
            HomePreferences(strings("order"), migrated, map, obj.optBoolean("compact"), obj.optBoolean("subtitles", true), obj.optBoolean("playButtons", true))
        }.getOrDefault(HomePreferences())
    }
}


/** Disk restore comes before any local-only or empty Home presentation. */
internal fun showHomeSkeleton(snapshotReady:Boolean, hasOnlineContent:Boolean, initialFetchComplete:Boolean):Boolean =
    !snapshotReady || (!hasOnlineContent && !initialFetchComplete)
