package `in`.nishantapps.vesper.data.library

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.home.HomeLayout
import `in`.nishantapps.vesper.playback.history.*
import org.json.JSONObject

internal enum class LibraryFilter(val label:String) { ALL("All"), HISTORY("History"), DOWNLOADS("Downloads"), PLAYLISTS("Playlists"), SAVED("Saved"), DEVICE("On device") }
internal enum class LibraryLayoutTarget(val label:String) {
    ALL("All sections"), HISTORY("History"), DOWNLOADS("Downloads"), PLAYLISTS("Playlists"), SAVED("Saved music"), DEVICE("On your device")
}
internal data class LibraryGroup(val target:LibraryLayoutTarget,val records:List<Record>) {
    val label get()=target.label
}
internal data class LibraryViewPreferences(
    val default:HomeLayout=HomeLayout.AUTO,
    val overrides:Map<LibraryLayoutTarget,HomeLayout> = emptyMap()
) {
    fun choice(target:LibraryLayoutTarget):HomeLayout =
        if(target==LibraryLayoutTarget.ALL)default else overrides[target] ?: default
    fun layout(target:LibraryLayoutTarget):HomeLayout =
        choice(target).let { if(it==HomeLayout.AUTO)HomeLayout.VERTICAL else it }
    fun choose(target:LibraryLayoutTarget,layout:HomeLayout):LibraryViewPreferences =
        if(target==LibraryLayoutTarget.ALL)copy(default=layout,overrides=emptyMap())
        else copy(overrides=overrides+(target to layout))
    fun encode():String=JSONObject().put("default",default.name)
        .put("sections",JSONObject().apply { overrides.forEach{(key,value)->put(key.name,value.name)} }).toString()
    companion object {
        fun decode(raw:String?,legacyGrid:Boolean=false):LibraryViewPreferences {
            val fallback=LibraryViewPreferences(if(legacyGrid)HomeLayout.GRID else HomeLayout.AUTO)
            return runCatching {
                if(raw==null)return fallback
                val json=JSONObject(raw)
                val default=runCatching { HomeLayout.valueOf(json.optString("default")) }.getOrDefault(fallback.default)
                val sections=json.optJSONObject("sections")
                val map=LibraryLayoutTarget.entries.filter{it!=LibraryLayoutTarget.ALL}.mapNotNull { key ->
                    runCatching { key to HomeLayout.valueOf(sections?.optString(key.name).orEmpty()) }.getOrNull()
                }.toMap()
                LibraryViewPreferences(default,map)
            }.getOrDefault(fallback)
        }
    }
}

internal const val LIBRARY_PREVIEW_LIMIT=6
internal const val LIBRARY_PAGE_LIMIT=24
internal fun <T> libraryPage(items:List<T>,preview:Boolean,page:Int=0):List<T> {
    val limit=if(preview)LIBRARY_PREVIEW_LIMIT else LIBRARY_PAGE_LIMIT
    val start=if(preview)0 else page.coerceIn(0,((items.size-1).coerceAtLeast(0))/limit)*limit
    return items.drop(start).take(limit)
}
/** The overview is one recent-items rail, not a miniature dated history page. */
internal fun libraryHistoryPreview(entries:List<ListeningEntry>):List<Record> =
    entries.sortedByDescending { it.playedAt ?: Long.MIN_VALUE }
        .distinctBy { it.record.id }.take(LIBRARY_PREVIEW_LIMIT).map { it.displayRecord() }

/** Keep source order, prefer imported/playlist metadata and avoid duplicates across groups in All. */
internal fun libraryGroups(
    playlists:List<Record>, saved:List<Record>, local:List<Record>, filter:LibraryFilter
):List<LibraryGroup> {
    val device=local.filterNot { it.isDemo }.distinctBy { it.id }
    val favorites=saved.filterNot { it.isDemo }.distinctBy { it.id }
    val lists=(playlists+favorites.filter { it.remoteKind==YouTubeKind.PLAYLIST })
        .filterNot { it.isDemo }.distinctBy { it.id }
    val seen=mutableSetOf<String>()
    val groups=when(filter) {
        LibraryFilter.ALL -> listOf(LibraryGroup(LibraryLayoutTarget.PLAYLISTS,lists),
            LibraryGroup(LibraryLayoutTarget.SAVED,favorites.filter { item -> item.source!=Source.LOCAL }),
            LibraryGroup(LibraryLayoutTarget.DEVICE,device))
        LibraryFilter.HISTORY,LibraryFilter.DOWNLOADS -> emptyList()
        LibraryFilter.PLAYLISTS -> listOf(LibraryGroup(LibraryLayoutTarget.PLAYLISTS,lists))
        LibraryFilter.SAVED -> listOf(LibraryGroup(LibraryLayoutTarget.SAVED,favorites))
        LibraryFilter.DEVICE -> listOf(LibraryGroup(LibraryLayoutTarget.DEVICE,device))
    }
    return groups.map { group -> group.copy(records=group.records.filter { seen.add(it.id) }) }
        .filter { it.records.isNotEmpty() }
}
