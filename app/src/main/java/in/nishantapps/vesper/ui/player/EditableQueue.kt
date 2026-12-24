package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.playback.QueueDragSlot
import `in`.nishantapps.vesper.playback.queueDragDestination
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private data class QueueRow(val key:String,val index:Int,val track:Track)

private fun queueRows(tracks:List<Track>,current:Int):List<QueueRow> {
    val counts=mutableMapOf<String,Int>()
    return tracks.mapIndexedNotNull { index,track ->
        val occurrence=counts.getOrDefault(track.id,0)
        counts[track.id]=occurrence+1
        if(index>current) QueueRow("${track.id}:$occurrence",index,track) else null
    }
}

@Composable
internal fun EditableQueue(m:RoomModel) {
    val record=m.currentRecord ?: return
    val tracks=record.tracks
    val current=m.trackIndex
    var adding by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    if(adding) {
        QueueSongPicker(m,tracks.getOrNull(current)?.isRemoteTrack==true,onBack={adding=false})
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Headline(stringResource(R.string.ui_up_next),28)
                Text(stringResource(R.string.ui_value_upcoming_value_tracks , ((tracks.size-current-1).coerceAtLeast(0)).toString(), (tracks.size).toString()),color=Muted,fontSize=12.sp)
            }
            GlassActionButton(onClick={confirm=true},enabled=current<tracks.lastIndex || m.remoteQueueContinuation!=null) {
                Text(stringResource(R.string.ui_clear),color=Accent)
            }
            IconButton(onClick={adding=true}) { Icon(RecordIcons.Add,stringResource(R.string.ui_add_songs_to_queue),tint=Accent) }
        }
        if(confirm) Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_clear_upcoming_songs),Modifier.weight(1f),color=Ink,fontSize=13.sp)
            GlassActionButton(onClick={confirm=false}) { Text(stringResource(R.string.ui_cancel)) }
            GlassActionButton(onClick={m.clearUpcomingQueue();confirm=false}) { Text(stringResource(R.string.ui_clear),color=Accent) }
        }
        HorizontalDivider(color=Ink.copy(alpha=.10f))
        tracks.getOrNull(current)?.let { track ->
            Text(stringResource(R.string.ui_now_playing_062570083),Modifier.padding(start=16.dp,top=12.dp),fontSize=11.sp,color=Accent,fontWeight=FontWeight.SemiBold)
            QueueTrackLine(record,track,Modifier.fillMaxWidth(),selected=true,onClick={m.playQueueIndex(current)},
                quality=m.qualityBadgeFor(track),onQualityClick={m.qualityProfileFor(track)?.let{m.openQualityDetails(track,it)}}) {
                Icon(RecordIcons.Equalizer,stringResource(R.string.ui_now_playing),tint=Accent,modifier=Modifier.padding(end=15.dp).size(22.dp))
            }
        }
        HorizontalDivider(color=Ink.copy(alpha=.10f))
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_up_next_ef2ae27c0),Modifier.weight(1f),fontSize=11.sp,color=Muted,fontWeight=FontWeight.SemiBold)
            Text(if(m.smartShuffle)stringResource(R.string.ui_smart_order_swipe_to_remove) else if(m.shuffle)stringResource(R.string.ui_swipe_to_remove_drag_to_disable_shuffle) else stringResource(R.string.ui_swipe_to_remove_drag_to_reorder),fontSize=11.sp,color=Muted)
        }
        ReorderableQueueList(m,record,tracks,current,Modifier.weight(1f))
    }
}

@Composable
internal fun ReorderableQueueList(m:RoomModel,record:Record,tracks:List<Track>,current:Int,modifier:Modifier,
    playlist:Boolean=false,allowReorder:Boolean=true,
    onMove:(Int,Int)->Boolean=m::moveQueueItem,onRemove:(Int)->Unit=m::removeQueueItem,
    onPlay:(Int)->Unit=m::playQueueIndex) {
    val move by rememberUpdatedState(onMove)
    val remove by rememberUpdatedState(onRemove)
    val reorder by rememberUpdatedState(allowReorder)
    val rows=remember(tracks,current) { queueRows(tracks,current) }
    val state=rememberLazyListState()
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragCenter by remember { mutableFloatStateOf(0f) }
    var dragHeight by remember { mutableIntStateOf(0) }
    // Preview the new order locally; commit one Media3 move only on release.
    var preview by remember { mutableStateOf<List<String>?>(null) }
    var originalKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    val latestRows by rememberUpdatedState(rows)
    val byKey=remember(rows) { rows.associateBy { it.key } }
    val visualRows=preview?.mapNotNull(byKey::get) ?: rows
    val density=LocalDensity.current
    val edge=with(density){56.dp.toPx()}
    val handle=with(density){48.dp.toPx()}

    fun slideNeighbors() {
        val key=dragKey ?: return
        val order=preview ?: return
        val from=order.indexOf(key)
        if(from<0 || latestRows.map { it.key }!=originalKeys) return
        val visible=state.layoutInfo.visibleItemsInfo
        // Wait for layout to catch up with the last preview move; stale slots
        // otherwise cause the row to bounce back and forth under a still finger.
        if(visible.any { it.index<order.size && order[it.index]!=it.key }) return
        val slots=visible.filter { it.index in order.indices && it.key!=key }
        val to=queueDragDestination(from,dragCenter,slots.map {
            QueueDragSlot(it.index,it.offset+it.size/2f)
        })
        if(to!=from) preview=order.toMutableList().apply { add(to,removeAt(from)) }
    }

    LaunchedEffect(dragKey) {
        while(dragKey!=null) {
            val info=state.layoutInfo
            val bottom=info.viewportEndOffset.toFloat()
            val top=info.viewportStartOffset.toFloat()
            val amount=when {
                dragCenter<top+edge -> -((top+edge-dragCenter)/edge).coerceIn(0f,2f)*18f
                dragCenter>bottom-edge -> ((dragCenter-bottom+edge)/edge).coerceIn(0f,2f)*18f
                else -> 0f
            }
            if(amount!=0f) state.scrollBy(amount)
            slideNeighbors()
            withFrameNanos { }
        }
    }
    // The finger owns a separate overlay; the list reserves a moving empty slot.
    // Stable item keys let Compose spring the neighboring rows into that slot.
    Box(modifier.fillMaxWidth().clipToBounds().pointerInput(state,handle,playlist) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            val gripEnd=size.width-(if(playlist)handle else 0f)
            if(!reorder || down.position.x<gripEnd-handle || down.position.x>=gripEnd)return@awaitEachGesture
            val keys=latestRows.map { it.key }
            val item=state.layoutInfo.visibleItemsInfo.firstOrNull {
                down.position.y>=it.offset && down.position.y<it.offset+it.size && it.key in keys
            } ?: return@awaitEachGesture
            val key=item.key as? String ?: return@awaitEachGesture
            val offset=item.offset+item.size/2f-down.position.y
            down.consume()
            originalKeys=keys
            preview=keys
            dragHeight=item.size
            dragCenter=down.position.y+offset
            dragKey=key
            try {
                while(true) {
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    val change=event.changes.firstOrNull { it.id==down.id } ?: break
                    if(!change.pressed) {
                        slideNeighbors()
                        val destination=preview?.indexOf(key) ?: -1
                        val active=latestRows
                        if(active.map { it.key }==originalKeys && destination in active.indices) {
                            val from=active.firstOrNull { it.key==key }
                            val to=active[destination]
                            if(from!=null && from.index!=to.index) move(from.index,to.index)
                        }
                        change.consume()
                        break
                    }
                    if(latestRows.map { it.key }!=originalKeys) break
                    dragCenter=change.position.y+offset
                    slideNeighbors()
                    change.consume()
                }
            } finally {
                dragKey=null
                preview=null
            }
        }
    }) {
    LazyColumn(Modifier.fillMaxSize(),state=state,userScrollEnabled=dragKey==null) {
        items(visualRows,key={it.key}) { row ->
            val dragging=dragKey==row.key
            Column(Modifier.fillMaxWidth()
                .animateItem(fadeInSpec=null,fadeOutSpec=null,
                    placementSpec=if(dragging)null else spring(dampingRatio=.84f,stiffness=Spring.StiffnessMediumLow))
                .graphicsLayer { alpha=if(dragging)0f else 1f }) {
                val line: @Composable ()->Unit = {
                QueueTrackLine(record,row.track,Modifier.fillMaxWidth(),onClick={if(dragKey==null)onPlay(row.index)},
                    onLongClick=if(playlist) {{ m.openSongMenu(record,row.track) }} else null,
                    quality=m.qualityBadgeFor(row.track),onQualityClick={m.qualityProfileFor(row.track)?.let{m.openQualityDetails(row.track,it)}}) {
                    if(allowReorder)Box(Modifier.size(48.dp).semantics {
                        contentDescription=appText(R.string.ui_drag_value_to_reorder , (row.track.title).toString())
                        customActions=buildList {
                            if(row.index>current+1)add(CustomAccessibilityAction(appText(R.string.ui_move_up)){onMove(row.index,row.index-1)})
                            if(row.index<tracks.lastIndex)add(CustomAccessibilityAction(appText(R.string.ui_move_down)){onMove(row.index,row.index+1)})
                        }
                    },contentAlignment=Alignment.Center) {
                        QueueDragGrip(Muted)
                    }
                    if(playlist)IconButton(onClick={onRemove(row.index)},enabled=dragKey==null,modifier=Modifier.size(48.dp)) {
                        Icon(RecordIcons.Close,stringResource(R.string.ui_remove_eb4aaecbd)+row.track.title,tint=Muted,modifier=Modifier.size(19.dp))
                    }
                }
                }
                if(playlist)line()
                else key(rows) {
                    SwipeQueueRow(enabled=dragKey==null,trackTitle=row.track.title,onRemove={
                        // Resolve against the same queue snapshot. If playback advances
                        // or the queue is edited during dismissal, do not remove a different song.
                        val active=latestRows
                        if(dragKey==null && active==rows && active.any{it.key==row.key && it.index==row.index})
                            remove(row.index)
                    },content=line)
                }
                HorizontalDivider(color=Ink.copy(alpha=.075f))
            }
        }
        if(!playlist && m.remoteQueueLoading) item("loading") {
            Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp,color=Accent)
                Text(stringResource(R.string.ui_loading_upcoming_songs),color=Muted,fontSize=13.sp)
            }
        } else if(!playlist && rows.isEmpty()) item("empty") {
            Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(m.remoteQueueError ?: stringResource(R.string.ui_no_upcoming_songs),color=Muted,fontSize=13.sp)
                if(m.canLoadRecommendations) GlassActionButton(onClick=m::retryQueueRecommendations) { Text(stringResource(R.string.ui_load_recommendations)) }
            }
        }
        if(!playlist && m.remoteQueueContinuation!=null && !m.remoteQueueLoading) item("more") {
            GlassActionButton(onClick=m::loadMoreRemoteQueue,modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_load_more_recommendations)) }
        }
    }
        dragKey?.let(byKey::get)?.let { row ->
            Column(Modifier.fillMaxWidth().offset { IntOffset(0,(dragCenter-dragHeight/2f).roundToInt()) }
                .zIndex(2f).clearAndSetSemantics {}) {
                QueueTrackLine(record,row.track,Modifier.fillMaxWidth(),selected=true,onClick={}) {
                    Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) { QueueDragGrip(Accent) }
                    if(playlist)Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
                        Icon(RecordIcons.Close,null,tint=Muted,modifier=Modifier.size(19.dp))
                    }
                }
                HorizontalDivider(color=Accent.copy(alpha=.35f))
            }
        }
    }
}

/**
 * Material's horizontal drag competes with list scrolling using touch slop.
 * The parent owns only the dedicated reorder grip; all other row space can
 * dismiss in either direction. A short swipe springs back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeQueueRow(enabled:Boolean,trackTitle:String,onRemove:()->Unit,
                          content:@Composable ()->Unit) {
    val remove by rememberUpdatedState(onRemove)
    val canRemove by rememberUpdatedState(enabled)
    val swipe=rememberSwipeToDismissBoxState(positionalThreshold={it*.45f})
    LaunchedEffect(swipe.currentValue) {
        if(swipe.currentValue!=SwipeToDismissBoxValue.Settled) {
            if(canRemove)remove()
            // Reset if the model rejected the removal; the next item must not
            // inherit a dismissed state, including repeated copies of a track.
            swipe.reset()
        }
    }
    SwipeToDismissBox(state=swipe,
        modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).semantics {
            customActions=listOf(CustomAccessibilityAction(appText(R.string.ui_remove_value_from_queue , (trackTitle).toString())){
                if(enabled){remove();true}else false
            })
        },enableDismissFromStartToEnd=true,enableDismissFromEndToStart=true,
        gesturesEnabled=enabled,backgroundContent={
            val direction=swipe.dismissDirection
            if(direction!=SwipeToDismissBoxValue.Settled) {
                val right=direction==SwipeToDismissBoxValue.StartToEnd
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xffb65f5a).copy(alpha=.22f))
                    .padding(horizontal=20.dp),contentAlignment=if(right)Alignment.CenterStart else Alignment.CenterEnd) {
                    Icon(SongMenuIcons.Dismiss,null,tint=androidx.compose.ui.graphics.Color(0xffe7a49d),
                        modifier=Modifier.size(24.dp))
                }
            }
        }) { content() }
}

@Composable
private fun QueueDragGrip(color:androidx.compose.ui.graphics.Color) {
    Canvas(Modifier.size(21.dp)) {
        for(i in 0..2) drawLine(color,Offset(size.width*.15f,size.height*(.25f+i*.25f)),
            Offset(size.width*.85f,size.height*(.25f+i*.25f)),strokeWidth=1.7.dp.toPx())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QueueTrackLine(record:Record,track:Track,modifier:Modifier=Modifier,selected:Boolean=false,
    onClick:()->Unit,onLongClick:(()->Unit)?=null,quality:String?=null,onQualityClick:(()->Unit)?=null,actions:@Composable RowScope.()->Unit) {
    val song=SongMenuTarget(record,track).song
    Row(modifier.heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).then(if(onLongClick!=null)Modifier.combinedClickable(onClick=onClick,onLongClick=onLongClick) else Modifier.clickable(onClick=onClick)).padding(start=16.dp,top=9.dp,bottom=9.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Cover(song,Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                Text(track.title,color=if(selected)Accent else Ink,fontSize=15.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    if(record.isMixedQueue) ProviderIcon(song.source,Modifier.size(13.dp),Muted)
                    Text(song.artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                        modifier=Modifier.weight(1f,fill=false))
                    quality?.takeIf{it.isNotBlank()}?.let { QualityTag(it,modifier=if(onQualityClick!=null)Modifier.clickable(onClickLabel="Audio quality details",onClick=onQualityClick) else Modifier) }
                }
            }
        }
        actions()
    }
}

@Composable
internal fun QueueSongPicker(m:RoomModel,initialOnline:Boolean,onBack:()->Unit,
    playlistId:String?=null) {
    var online by remember { mutableStateOf(initialOnline) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Record>()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val queued=(if(playlistId!=null)m.nativePlaylists.firstOrNull { it.id==playlistId }?.tracks.orEmpty()
        else m.currentRecord?.tracks.orEmpty()).mapTo(mutableSetOf()) { it.id }
    LaunchedEffect(query,m.youtubeAccountRevision,online) {
        loading=true;failed=false;results=emptyList()
        try {
            if(query.isNotBlank())delay(300)
            results=m.searchQueueSongs(query,online)
        } catch(cancel:kotlinx.coroutines.CancellationException) { throw cancel }
        catch(_:Exception) { failed=true }
        finally { loading=false }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=onBack) { Icon(RecordIcons.Back,if(playlistId==null)stringResource(R.string.ui_back_to_queue) else stringResource(R.string.ui_back_to_playlist),tint=Ink) }
            Column(Modifier.weight(1f)) {
                Headline(stringResource(R.string.ui_add_songs),25)
                Text(if(online)stringResource(R.string.ui_search_youtube_music) else stringResource(R.string.ui_search_on_device_music),color=Muted,fontSize=12.sp)
            }
            GlassActionButton(onClick=onBack) { Text(stringResource(R.string.ui_done),color=Accent) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassChoiceChip(selected=online,onClick={online=true},label={Text(stringResource(R.string.ui_youtube_music_8f8af6c32))},
                leadingIcon={ProviderIcon(Source.YOUTUBE,Modifier.size(16.dp),Ink)})
            GlassChoiceChip(selected=!online,onClick={online=false},label={Text(stringResource(R.string.ui_on_device))},
                leadingIcon={ProviderIcon(Source.LOCAL,Modifier.size(16.dp),Ink)})
        }
        GlassTextField(query,{query=it},Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),
            singleLine=true,placeholder={Text(stringResource(R.string.ui_search_songs))},leadingIcon={Icon(RecordIcons.Search,null)})
        if(loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
        if(failed) Text(stringResource(R.string.ui_search_unavailable_try_another_query),Modifier.padding(16.dp),color=Muted)
        else if(!loading && results.isEmpty()) Text(if(query.isBlank())stringResource(R.string.ui_search_for_a_song_to_add) else stringResource(R.string.ui_no_songs_found),Modifier.padding(16.dp),color=Muted)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(results,key={it.id}) { song ->
                val track=song.tracks.firstOrNull() ?: return@items
                val added=track.id in queued
                val add:()->Unit={
                    val target=SongMenuTarget(song,track)
                    if(playlistId==null)m.enqueueSong(target,false) else m.addPlaylistSong(playlistId,target)
                    Unit
                }
                QueueTrackLine(song,track,onClick={if(!added)add()},quality=m.qualityBadgeFor(track),onQualityClick={m.qualityProfileFor(track)?.let{m.openQualityDetails(track,it)}}) {
                    IconButton(onClick=add,enabled=!added) {
                        Icon(if(added)RecordIcons.Done else RecordIcons.Add,if(added)stringResource(R.string.ui_already_added) else stringResource(R.string.ui_add)+song.title,
                            tint=if(added)Muted else Accent)
                    }
                }
                HorizontalDivider(color=Ink.copy(alpha=.075f))
            }
        }
    }
}
