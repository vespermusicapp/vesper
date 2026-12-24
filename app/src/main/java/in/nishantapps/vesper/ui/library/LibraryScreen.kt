package `in`.nishantapps.vesper.ui.library

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.localization.uiText


import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.history.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.home.*
import `in`.nishantapps.vesper.ui.search.*
import `in`.nishantapps.vesper.extensions.*

import androidx.compose.foundation.*
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

private fun LibraryLayoutTarget.filter():LibraryFilter=when(this) {
    LibraryLayoutTarget.HISTORY->LibraryFilter.HISTORY
    LibraryLayoutTarget.DOWNLOADS->LibraryFilter.DOWNLOADS
    LibraryLayoutTarget.PLAYLISTS->LibraryFilter.PLAYLISTS
    LibraryLayoutTarget.SAVED->LibraryFilter.SAVED
    LibraryLayoutTarget.DEVICE->LibraryFilter.DEVICE
    LibraryLayoutTarget.ALL->LibraryFilter.ALL
}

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryScreen(m:RoomModel,scroll:LazyListState,openAddMenu:()->Unit,bottomClearance:Dp,topClearance:Dp,onLayout:(LibraryLayoutTarget)->Unit,clearHistory:()->Unit,refreshPlaylists:()->Unit,openMixes:()->Unit) {
    val filter=m.libraryFilter.takeUnless{!FeatureFlags.DOWNLOADS && it==LibraryFilter.DOWNLOADS} ?: LibraryFilter.ALL
    val layouts=m.libraryViews
    val saved=m.records.filter { it.id in m.liked }
    val groups=libraryGroups(m.nativePlaylistRecords+m.remoteLikedPlaylists,saved,
        if(FeatureFlags.DOWNLOADS)m.deviceRecords else m.localRecords,filter)
    val history=m.listeningHistory
    val downloads=m.downloadedRecords
    val preview=filter==LibraryFilter.ALL
    val extensions=rememberExtensions()
    var page by remember(filter) { mutableIntStateOf(0) }
    var historyQuery by remember(m.youtubeAccountRevision){mutableStateOf("")}
    var historyKind by remember(m.youtubeAccountRevision){mutableStateOf(HistoryKind.ALL)}
    var historyRange by remember(m.youtubeAccountRevision){mutableStateOf(HistoryRange.ALL)}
    var removing by remember(m.youtubeAccountRevision){mutableStateOf<ListeningEntry?>(null)}
    val zone=ZoneId.systemDefault()
    var today by remember(zone) { mutableStateOf(LocalDate.now(zone)) }
    LaunchedEffect(zone) {
        while(true) { today=LocalDate.now(zone);delay(30_000) }
    }
    val filteredHistory=remember(history,historyQuery,historyKind,historyRange,today,zone) {
        filterHistory(history,historyQuery,historyKind,historyRange,today,zone)
    }
    LaunchedEffect(historyQuery,historyKind,historyRange){page=0}
    removing?.let{entry->
        AlertDialog(onDismissRequest={removing=null},title={Text(stringResource(R.string.ui_remove_from_history))},
            text={Text(entry.record.title+stringResource(R.string.ui_will_be_removed_from_this_day_s_recent_history_listening_insig))},
            confirmButton={TextButton(onClick={m.removeListeningEntry(entry);removing=null}){Text(stringResource(R.string.ui_remove))}},
            dismissButton={TextButton(onClick={removing=null}){Text(stringResource(R.string.ui_cancel))}})
    }
    val total=when(filter) {
        LibraryFilter.HISTORY->filteredHistory.size
        LibraryFilter.DOWNLOADS->downloads.size
        else->groups.sumOf{it.records.size}
    }
    val lastPage=((total-1).coerceAtLeast(0))/LIBRARY_PAGE_LIMIT
    LaunchedEffect(lastPage) { if(page>lastPage)page=lastPage }
    val recent=if(preview)libraryHistoryPreview(history) else emptyList()
    val days=if(filter==LibraryFilter.HISTORY)
        libraryPage(filteredHistory,false,page).groupBy{it.date(zone)}
        else emptyMap()
    val showHistory=filter==LibraryFilter.ALL || filter==LibraryFilter.HISTORY
    val showDownloads=FeatureFlags.DOWNLOADS && (filter==LibraryFilter.ALL || filter==LibraryFilter.DOWNLOADS)
    val scope=rememberCoroutineScope()
    val pull=rememberPullToRefreshState()
    var refreshing by remember { mutableStateOf(false) }
    var requested by remember(m.youtubeAccountRevision) { mutableStateOf(false) }
    LaunchedEffect(m.youtubeAccountConnected,m.youtubeAccountRevision) {
        requested=true
        if(m.youtubeAccountConnected)m.loadLikedPlaylists()
    }
    fun refresh() {
        if(!m.youtubeAccountConnected || refreshing || m.remoteLikedPlaylistsLoading)return
        refreshing=true
        scope.launch {
            try { m.loadLikedPlaylists() }
            finally { refreshing=false }
        }
    }
    LaunchedEffect(filter,page) { scroll.scrollToItem(0) }
    val canShowPlaylists=filter==LibraryFilter.ALL || filter==LibraryFilter.PLAYLISTS
    val waiting=canShowPlaylists && m.youtubeAccountConnected &&
        (!requested || m.remoteLikedPlaylistsLoading) && m.remoteLikedPlaylists.isEmpty()
    Column(Modifier.fillMaxSize().padding(top=(topClearance-64.dp).coerceAtLeast(0.dp))) {
        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=16.dp,top=12.dp,bottom=10.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(filter==LibraryFilter.HISTORY) {
                GlassIcon(RecordIcons.Back,stringResource(R.string.ui_back_to_library),size=42) { m.libraryFilter=LibraryFilter.ALL }
                Text(stringResource(R.string.ui_recently_played),Modifier.weight(1f),color=Ink,fontSize=24.sp,fontWeight=FontWeight.Medium)
                if(history.isNotEmpty())GlassActionButton(onClick=clearHistory){Text(stringResource(R.string.ui_clear_history),color=Accent)}
            } else {
                Text(stringResource(R.string.ui_library),Modifier.weight(1f),color=Ink,fontSize=24.sp,fontWeight=FontWeight.Medium)
                GlassIcon(RecordIcons.GridView,stringResource(R.string.ui_choose_library_layout),size=42) { onLayout(LibraryLayoutTarget.ALL) }
                GlassIcon(RecordIcons.AddWidget,stringResource(R.string.ui_add_to_library),size=42,onClick=openAddMenu)
            }
        }
        if(filter==LibraryFilter.HISTORY) {
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                GlassTextField(historyQuery,{historyQuery=it.take(200)},singleLine=true,placeholder={Text(stringResource(R.string.ui_search_history))},
                    trailingIcon={if(historyQuery.isNotEmpty())IconButton(onClick={historyQuery=""}){Icon(RecordIcons.Close,stringResource(R.string.ui_clear_search),tint=Muted)}})
                LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    items(HistoryKind.entries){kind->SearchFilterChip(kind.label,historyKind==kind){historyKind=kind}}
                }
                LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    items(HistoryRange.entries){range->SearchFilterChip(range.label,historyRange==range){historyRange=range}}
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ui_value_entries , (filteredHistory.size).toString()),Modifier.weight(1f),color=Muted,fontSize=12.sp)
                    val playable=recentSongRecords(filteredHistory,m.localRecords,1).isNotEmpty()
                    GlassIcon(RecordIcons.Play,stringResource(R.string.ui_replay_matching_songs),size=36){if(playable)m.playListeningHistory(filteredHistory) else m.message=appText(R.string.ui_no_playable_songs_in_this_history)}
                    GlassIcon(RecordIcons.Shuffle,stringResource(R.string.ui_shuffle_matching_songs),size=36){if(playable)m.playListeningHistory(filteredHistory,true) else m.message=appText(R.string.ui_no_playable_songs_in_this_history)}
                }
            }
        }
        if(filter!=LibraryFilter.HISTORY)LazyRow(contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            items(LibraryFilter.entries.filter{FeatureFlags.DOWNLOADS || it!=LibraryFilter.DOWNLOADS},key={it.name}) { item ->
                SearchFilterChip(uiText(item.label),filter==item){m.libraryFilter=item}
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().pullToRefresh(isRefreshing=refreshing,state=pull,
            enabled=canShowPlaylists && m.youtubeAccountConnected,onRefresh={refresh()})) {
            LazyColumn(Modifier.fillMaxSize(),state=scroll,
                contentPadding=PaddingValues(start=16.dp,end=16.dp,top=6.dp,bottom=bottomClearance+16.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(preview)item("personal-mixes") {
                    LibraryShortcut(RecordIcons.Shuffle,stringResource(R.string.ui_made_for_you),stringResource(R.string.ui_daily_mixes_and_personalized_recommendations),openMixes)
                }
                if(showHistory) {
                    if(preview)item("history-heading") {
                        LibraryHeading(stringResource(R.string.ui_history),null,onViewAll={m.libraryFilter=LibraryFilter.HISTORY})
                    }
                    if(history.isEmpty())item("history-empty") {
                        LibraryShortcut(RecordIcons.History,stringResource(R.string.ui_no_listening_history_yet),stringResource(R.string.ui_songs_you_play_will_appear_here),null)
                    } else if(preview) {
                        item("history-preview") {
                            LibraryArtworkRail(recent,112.dp,1f,m,compact=true)
                        }
                    } else {
                        if(filteredHistory.isEmpty())item("history-no-results") {
                            Text(stringResource(R.string.ui_no_history_matches_these_filters),color=Muted,fontSize=14.sp,modifier=Modifier.padding(12.dp))
                        }
                        for((date,entries) in days) {
                            val dateKey="history:"+date.toString()
                            item("$dateKey:heading") {
                                Text(uiText(HistoryDay(date,emptyList(),emptyList()).label(today)),Modifier.padding(start=4.dp,top=10.dp,bottom=4.dp),
                                    color=Ink,fontSize=19.sp,fontWeight=FontWeight.Medium)
                            }
                            items(entries,key={e->"$dateKey:${e.record.id}:${e.playedAt}"}) { entry ->
                                HistoryEntryRow(m,entry,zone,onRemove={removing=entry})
                            }
                        }
                    }
                }
                if(showDownloads) {
                    item("downloads-heading") {
                        LibraryHeading(stringResource(R.string.ui_downloads),downloads.size,
                            onLayout=if(downloads.isNotEmpty()) {{onLayout(LibraryLayoutTarget.DOWNLOADS)}} else null,
                            onViewAll=if(preview && downloads.isNotEmpty()) {{m.libraryFilter=LibraryFilter.DOWNLOADS}} else null)
                    }
                    if(downloads.isEmpty()) {
                        item("downloads-empty") {
                            Text(stringResource(R.string.ui_no_downloads),Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=12.dp),
                                color=Muted,fontSize=14.sp)
                        }
                    } else {
                        libraryLayoutItems(LibraryGroup(LibraryLayoutTarget.DOWNLOADS,
                            libraryPage(downloads,preview,page)),
                            layouts.layout(LibraryLayoutTarget.DOWNLOADS),m)
                    }
                }
                // Keep the sync action available even with no playlists yet.
                if(canShowPlaylists && groups.none { it.target==LibraryLayoutTarget.PLAYLISTS }) {
                    item("playlist-empty-heading") {
                        LibraryHeading(stringResource(R.string.ui_playlists),if(waiting)null else 0,onSync=refreshPlaylists)
                    }
                }
                if(waiting) {
                    items(3,key={"playlist-skeleton:"+it}) { SearchSkeletonRow() }
                } else if(preview && groups.none { it.target==LibraryLayoutTarget.PLAYLISTS }) {
                    item("playlist-empty-preview") {
                        LibraryShortcut(RecordIcons.Queue,stringResource(R.string.ui_no_playlists_yet),stringResource(R.string.ui_use_above_to_create_or_import_a_playlist),null)
                    }
                }
                if(canShowPlaylists && m.remoteLikedPlaylistsFailed) {
                    item("playlist-error") {
                        Row(Modifier.fillMaxWidth().glass(18).padding(12.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(stringResource(R.string.ui_couldn_t_refresh_playlists),Modifier.weight(1f),color=Muted,fontSize=13.sp)
                            GlassActionButton(onClick={refresh()}){Text(stringResource(R.string.ui_retry))}
                        }
                    }
                }
                if(filter==LibraryFilter.DEVICE) {
                    item("device-index-controls"){DeviceMusicControls(m)}
                }
                for(group in groups) {
                    item("heading:"+group.label) {
                        LibraryHeading(group.label,group.records.size,onLayout={onLayout(group.target)},
                            onViewAll=if(preview) {{m.libraryFilter=group.target.filter()}} else null,
                            onSync=if(group.target==LibraryLayoutTarget.PLAYLISTS)refreshPlaylists else null)
                    }
                    val visible=libraryPage(group.records,preview,page)
                    if(visible.isNotEmpty())libraryLayoutItems(group.copy(records=visible),layouts.layout(group.target),m)

                }
                if((preview || filter==LibraryFilter.DEVICE) && groups.none { it.target==LibraryLayoutTarget.DEVICE }) {
                    item("device-empty-heading") { LibraryHeading(LibraryLayoutTarget.DEVICE.label,0) }
                    item("device-empty") {
                        Text(uiText(if(m.deviceIndexBusy)stringResource(R.string.ui_scanning_device_music) else if(m.deviceIndexEnabled && !m.deviceIndexPermission)stringResource(R.string.ui_allow_music_access_to_discover_songs) else stringResource(R.string.ui_no_music_on_device)),Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=12.dp),
                            color=Muted,fontSize=14.sp)
                    }
                }
                if(preview) for(extension in extensions.filter{it.enabled}) {
                    for(card in extension.spec.cards.filter{it.slot==ExtensionSlot.LIBRARY}) {
                        item("extension:"+extension.spec.id+":"+card.id) {
                            ExtensionCardContent(extension,card,m)
                        }
                    }
                }
                if(!preview && lastPage>0)item("library-pagination") {
                    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.SpaceBetween) {
                        GlassActionButton(enabled=page>0,onClick={page--}){Text(stringResource(R.string.ui_previous))}
                        Text("${page+1} / ${lastPage+1}",color=Muted,fontSize=12.sp)
                        GlassActionButton(enabled=page<lastPage,onClick={page++}){Text(stringResource(R.string.ui_next))}
                    }
                }
                if(groups.isEmpty() && !waiting && !showHistory && !showDownloads && filter!=LibraryFilter.DEVICE) {
                    item("empty") {
                        val title=when(filter) {
                            LibraryFilter.HISTORY,LibraryFilter.DOWNLOADS,LibraryFilter.ALL -> "Your library is empty"
                            LibraryFilter.PLAYLISTS -> "No playlists yet"
                            LibraryFilter.SAVED -> "No saved music yet"
                            LibraryFilter.DEVICE -> "No imported music yet"
                        }
                        val detail=when(filter) {
                            LibraryFilter.HISTORY,LibraryFilter.DOWNLOADS,LibraryFilter.ALL -> "Save music you enjoy or import audio from your phone."
                            LibraryFilter.PLAYLISTS -> "Use + above to create or import a playlist, or Sync to connect YouTube Music."
                            LibraryFilter.SAVED -> "Use the heart on a song or album to save it here."
                            LibraryFilter.DEVICE -> "Use + above to import an audio file."
                        }
                        Column(Modifier.fillMaxWidth().glass(22).padding(horizontal=20.dp,vertical=32.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            Icon(when(filter){
                                LibraryFilter.PLAYLISTS->RecordIcons.Queue
                                LibraryFilter.SAVED->RecordIcons.Heart
                                LibraryFilter.DEVICE->RecordIcons.Note
                                else->RecordIcons.Library
                            },null,Modifier.size(34.dp),tint=Accent)
                            Text(title,color=Ink,fontWeight=FontWeight.Medium,fontSize=17.sp)
                            Text(detail,color=Muted,fontSize=13.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            if(filter==LibraryFilter.SAVED)
                                GlassActionButton(onClick={m.navigate(Screen.SEARCH)}){Text(stringResource(R.string.ui_find_music))}
                        }
                    }
                }
            }
            if(canShowPlaylists && m.youtubeAccountConnected)PullToRefreshDefaults.Indicator(
                state=pull,isRefreshing=refreshing,modifier=Modifier.align(Alignment.TopCenter),
                containerColor=Night.copy(alpha=.92f),color=Accent)
        }
    }
}

@Composable
private fun HistoryEntryRow(m:RoomModel,entry:ListeningEntry,zone:ZoneId,onRemove:()->Unit) {
    val record=entry.displayRecord()
    val time=entry.playedAt?.let{java.time.Instant.ofEpochMilli(it).atZone(zone)
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))}
    Row(Modifier.fillMaxWidth().glass(16,.65f).songClickable(m,record){m.openHistoryEntry(entry)}.padding(8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Cover(record,Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
        Column(Modifier.weight(1f)) {
            Text(record.title,color=Ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(listOfNotNull(if(entry.playlist)stringResource(R.string.ui_playlist) else record.artist.takeIf{it.isNotBlank()},time).joinToString(" · "),
                color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        if(!entry.playlist)GlassIcon(RecordIcons.Play,stringResource(R.string.ui_replay)+record.title,size=34){m.openHistoryEntry(entry)}
        GlassIcon(RecordIcons.Close,stringResource(R.string.ui_remove_eb4aaecbd)+record.title+stringResource(R.string.ui_from_history),size=34,onClick=onRemove)
    }
}

private fun LazyListScope.libraryLayoutItems(group:LibraryGroup,layout:HomeLayout,m:RoomModel,key:String=group.target.name) {
    val records=group.records
    if(records.isEmpty())return
    when(layout) {
        HomeLayout.AUTO,HomeLayout.VERTICAL -> {
            items(records,key={"library:"+key+":"+it.id}) { record ->
                SearchResultRow(record,m=m){m.open(record)}
            }
        }
        HomeLayout.GRID -> {
            items(records.chunked(2),key={"grid:"+key+":"+it.first().id}) { pair ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    pair.forEach { record -> LibraryArtworkCard(record,Modifier.weight(1f),m=m){m.open(record)} }
                    if(pair.size==1)Spacer(Modifier.weight(1f))
                }
            }
        }
        HomeLayout.CAROUSEL,HomeLayout.WIDE -> item("rail:"+key) {
            val wide=layout==HomeLayout.WIDE
            LibraryArtworkRail(records,if(wide)248.dp else 150.dp,if(wide)1.65f else 1f,m)
        }
        HomeLayout.LIST -> item("rows:"+key) {
            val pageSize=minOf(4,records.size)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                items(records.chunked(4),key={it.first().id}) { page ->
                    Column(Modifier.width(300.dp).height((74.dp+6.dp)*pageSize-6.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        page.forEach { record -> SearchResultRow(record,m=m){m.open(record)} }
                    }
                }
            }
        }
        HomeLayout.FEATURE -> {
            item("feature:"+key) {
                val record=records.first()
                LibraryArtworkCard(record,Modifier.fillMaxWidth(),ratio=1.45f,m=m){m.open(record)}
            }
            if(records.size>1)item("feature-rail:"+key) {
                LibraryArtworkRail(records.drop(1),150.dp,1f,m)
            }
        }
    }
}

@Composable
private fun LibraryArtworkRail(records:List<Record>,width:Dp,ratio:Float,m:RoomModel,compact:Boolean=false) {
    LazyRow(horizontalArrangement=Arrangement.spacedBy(if(compact)8.dp else 12.dp)) {
        items(records,key={it.id}){record ->
            LibraryArtworkCard(record,Modifier.width(width),ratio,compact=compact,m=m){m.open(record)}
        }
    }
}

@Composable
private fun LibraryShortcut(icon:androidx.compose.ui.graphics.vector.ImageVector,title:String,detail:String,onClick:(()->Unit)?) {
    Row(Modifier.fillMaxWidth().glass(18,.7f)
        .then(if(onClick!=null)Modifier.clickable(onClick=onClick) else Modifier)
        .padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).glass(22),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(24.dp),tint=Accent)
        }
        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
            Text(uiText(title),color=Ink,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(uiText(detail),color=Muted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        if(onClick!=null)Icon(RecordIcons.Chevron,null,tint=Muted)
    }
}

@Composable
private fun LibraryHeading(label:String,count:Int?,onLayout:(()->Unit)?=null,onViewAll:(()->Unit)?=null,onSync:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().padding(start=4.dp,end=4.dp,top=12.dp,bottom=5.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if(onSync!=null) {
            Text(uiText(label),color=Ink,fontSize=19.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            GlassIcon(RecordIcons.Sync,stringResource(R.string.ui_sync_playlists),size=36,onClick=onSync)
            Spacer(Modifier.weight(1f))
        } else Text(uiText(label),Modifier.weight(1f),color=Ink,fontSize=19.sp,fontWeight=FontWeight.Medium,
            maxLines=1,overflow=TextOverflow.Ellipsis)
        if(count!=null)Text(count.toString(),color=Muted,fontSize=12.sp)
        if(onLayout!=null) {
            Spacer(Modifier.width(8.dp))
            GlassIcon(RecordIcons.GridView,stringResource(R.string.ui_choose)+label+stringResource(R.string.ui_layout),size=36,onClick=onLayout)
        }
        if(onViewAll!=null) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.glass(20).clickable(onClick=onViewAll).padding(horizontal=14.dp,vertical=10.dp)) {
                Text(stringResource(R.string.ui_view_all),color=Ink,fontSize=12.sp,fontWeight=FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun LibraryArtworkCard(record:Record,modifier:Modifier,ratio:Float=1f,compact:Boolean=false,m:RoomModel?=null,onClick:()->Unit) {
    val artist=record.remoteKind==YouTubeKind.ARTIST
    val type=when {
        record.isNativePlaylist -> "Playlist · ${record.tracks.size} songs"
        record.source==Source.LOCAL -> "On device"
        artist -> "Artist"
        record.remoteKind==YouTubeKind.PLAYLIST -> "Playlist"
        record.remoteKind==YouTubeKind.ALBUM -> "Album"
        else -> "Song"
    }
    Column(modifier.glass(18,.70f).then(if(m!=null)Modifier.songClickable(m,record,onClick=onClick) else Modifier.clickable(onClick=onClick)).padding(if(compact)6.dp else 8.dp),
        verticalArrangement=Arrangement.spacedBy(if(compact)4.dp else 6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio),contentAlignment=Alignment.Center) {
            if(artist)Cover(record,Modifier.fillMaxHeight().aspectRatio(1f).clip(CircleShape))
            else Cover(record,Modifier.matchParentSize().clip(RoundedCornerShape(12.dp)))
            if(record.playsDirectlyOnTap())GlassIcon(RecordIcons.Play,stringResource(R.string.ui_play_deec1e443)+record.title,
                Modifier.align(Alignment.BottomEnd).padding(if(compact)4.dp else 6.dp),size=if(compact)30 else 38,onClick=onClick)
        }
        Text(record.title,color=Ink,fontSize=if(compact)12.sp else 14.sp,fontWeight=FontWeight.Medium,maxLines=1,minLines=1,overflow=TextOverflow.Ellipsis)
        Text(if(artist || record.artist.isBlank())type else stringResource(R.string.ui_value_value_9d0183db6 , (type).toString(), (record.artist).toString()),
            color=Muted,fontSize=if(compact)10.sp else 11.sp,maxLines=1,minLines=1,overflow=TextOverflow.Ellipsis)
    }
}


@Composable
internal fun LibraryAddContent(onCreate:()->Unit,onImportPlaylist:()->Unit,onUpload:()->Unit,onDownload:()->Unit,importBusy:Boolean) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal=20.dp).padding(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Headline(stringResource(R.string.ui_add_to_library),28)
        LibraryShortcut(RecordIcons.PlaylistAdd,stringResource(R.string.ui_new_playlist),stringResource(R.string.ui_create_a_playlist_with_local_and_online_songs),onCreate)
        LibraryShortcut(RecordIcons.File,stringResource(R.string.ui_import_playlist),stringResource(R.string.ui_open_a_vesper_json_m3u_or_m3u8_file),
            if(importBusy)null else onImportPlaylist)
        if(FeatureFlags.DOWNLOADS)LibraryShortcut(RecordIcons.Download,stringResource(R.string.ui_download_audio),stringResource(R.string.ui_save_a_direct_audio_file_link),onDownload)
        LibraryShortcut(RecordIcons.Note,stringResource(R.string.ui_import_music),stringResource(R.string.ui_add_an_audio_file_to_on_your_device),onUpload)
    }
}
