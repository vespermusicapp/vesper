package `in`.nishantapps.vesper.ui.playlists

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.playlists.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.ReorderableQueueList
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class PlaylistSort(val labelRes:Int) { MANUAL(R.string.ui_custom_order), TITLE(R.string.ui_title), ARTIST(R.string.ui_artist) ;
    val label:String get()=appText(labelRes)
}

internal fun PlaylistSort.collectionLabel(native:Boolean):String =
    if(this==PlaylistSort.MANUAL && !native)"Default ordering" else label

/** Keep the collection display and playback order aligned. */
internal fun PlaylistSort.applyTo(tracks:List<Track>):List<Track> = when(this) {
    PlaylistSort.MANUAL -> tracks
    PlaylistSort.TITLE -> tracks.sortedBy { it.title.lowercase() }
    PlaylistSort.ARTIST -> tracks.sortedWith(compareBy<Track>{it.artist.orEmpty().lowercase()}.thenBy{it.title.lowercase()})
}

/** Editing belongs in a separate sheet, not the listening page. */
@Composable
internal fun PlaylistManageContent(m:RoomModel,record:Record,sort:PlaylistSort,
    onSort:(PlaylistSort)->Unit,onAdd:()->Unit,onDone:()->Unit) {
    val playlist=m.nativePlaylists.firstOrNull { it.id==record.id } ?: return
    var query by remember(record.id) { mutableStateOf("") }
    var choosingSort by remember(record.id) { mutableStateOf(false) }
    val visible=remember(record.tracks,query,sort) {
        sort.applyTo(record.tracks.filter { t ->
            query.isBlank() || t.title.contains(query.trim(),true) || t.artist.orEmpty().contains(query.trim(),true)
        })
    }
    val reorder=query.isBlank() && sort==PlaylistSort.MANUAL
    Column(Modifier.fillMaxWidth().heightIn(max=540.dp).padding(start=20.dp,end=20.dp,bottom=16.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ui_manage_songs),Modifier.weight(1f),color=Ink,fontSize=22.sp,fontWeight=FontWeight.Medium)
            GlassIcon(RecordIcons.Add,stringResource(R.string.ui_add_songs),size=40,onClick=onAdd)
            GlassIcon(RecordIcons.Done,stringResource(R.string.ui_done),size=40,onClick=onDone)
        }
        GlassTextField(query,{query=it.take(200)},Modifier.fillMaxWidth(),singleLine=true,
            placeholder={Text(stringResource(R.string.ui_search_in_playlist))},leadingIcon={Icon(RecordIcons.Search,null)},
            trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(RecordIcons.Close,stringResource(R.string.ui_clear_search))}})
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(visible.size.toString()+stringResource(R.string.ui_songs_9de65e3b2),Modifier.weight(1f),color=Muted,fontSize=13.sp)
            Box {
                GlassActionButton(onClick={choosingSort=true}) {
                    Text(sort.label,color=Ink)
                    Spacer(Modifier.width(8.dp))
                    Icon(RecordIcons.Down,stringResource(R.string.ui_sort_playlist),Modifier.size(18.dp),tint=Muted)
                }
                DropdownMenu(expanded=choosingSort,onDismissRequest={choosingSort=false}) {
                    PlaylistSort.entries.forEach { choice ->
                        DropdownMenuItem(text={Text(choice.label)},onClick={onSort(choice);choosingSort=false},
                            trailingIcon={if(sort==choice)Icon(RecordIcons.Done,stringResource(R.string.ui_selected))})
                    }
                }
            }
        }
        if(visible.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            Text(if(record.tracks.isEmpty())stringResource(R.string.ui_no_songs_yet) else stringResource(R.string.ui_no_matching_songs),color=Muted)
        } else ReorderableQueueList(m,record,visible,-1,Modifier.weight(1f).fillMaxWidth(),playlist=true,
            allowReorder=reorder,
            onMove={from,to->m.movePlaylistSong(playlist.id,from,to)},
            onRemove={index->visible.getOrNull(index)?.let { m.removePlaylistSong(playlist.id,it.id) }},
            onPlay={index->m.play(record.copy(tracks=visible),index);onDone()})
    }
}

@Composable
internal fun PlaylistEditor(m:RoomModel,existing:NativePlaylist?=null,song:SongMenuTarget?=null,
    onDone:(String)->Unit,onCancel:()->Unit) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title.orEmpty()) }
    var description by remember(existing?.id) { mutableStateOf(existing?.description.orEmpty()) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Headline(if(existing==null)stringResource(R.string.ui_new_playlist) else stringResource(R.string.ui_edit_playlist),28)
        if(song!=null)Text(stringResource(R.string.ui_add)+song.song.title,color=Muted,fontSize=13.sp,maxLines=2)
        GlassTextField(title,{title=it.take(100)},Modifier.fillMaxWidth(),singleLine=true,label={Text(stringResource(R.string.ui_name))})
        GlassTextField(description,{description=it.take(1000)},Modifier.fillMaxWidth(),
            label={Text(stringResource(R.string.ui_description_optional))},minLines=2,maxLines=4)
        GlassActionButton(enabled=title.isNotBlank(),modifier=Modifier.fillMaxWidth(),onClick={
            val id=if(existing==null)m.createPlaylist(title,description,song)
                else existing.id.takeIf { m.renamePlaylist(it,title,description) }
            id?.let(onDone)
        }){Text(if(existing==null)stringResource(R.string.ui_create_playlist) else stringResource(R.string.ui_save_changes))}
        GlassActionButton(onClick=onCancel,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_cancel))}
    }
}

@Composable
internal fun AddToPlaylistContent(m:RoomModel,target:SongMenuTarget,onNew:()->Unit,onDone:()->Unit) {
    Column(Modifier.fillMaxWidth().heightIn(max=420.dp).padding(horizontal=20.dp).padding(bottom=18.dp)) {
        Headline(stringResource(R.string.ui_add_to_playlist),28)
        Text(target.song.title,color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        GlassActionButton(onClick=onNew,modifier=Modifier.fillMaxWidth()) {
            Icon(RecordIcons.Add,null);Spacer(Modifier.width(8.dp));Text(stringResource(R.string.ui_new_playlist))
        }
        if(m.nativePlaylists.isEmpty())Text(stringResource(R.string.ui_create_your_first_playlist),color=Muted,modifier=Modifier.padding(vertical=16.dp))
        else LazyColumn(Modifier.heightIn(max=310.dp)) {
            items(m.nativePlaylists,key={it.id}) { p ->
                val already=p.tracks.any { it.id==target.track.id }
                val r=p.asRecord(m.localRecords)
                Row(Modifier.fillMaxWidth().clickable(enabled=!already){if(m.addPlaylistSong(p.id,target))onDone()}
                    .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Cover(r,Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                        Text(p.title,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(stringResource(R.string.ui_value_songs_21100ac6a , (p.tracks.size).toString()),color=Muted,fontSize=12.sp)
                    }
                    Icon(if(already)RecordIcons.Done else RecordIcons.Add,if(already)stringResource(R.string.ui_already_added) else stringResource(R.string.ui_add_dc08d5856),tint=if(already)Muted else Accent)
                }
                HorizontalDivider(color=Ink.copy(alpha=.07f))
            }
        }
        GlassActionButton(onClick=onDone,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_cancel))}
    }
}
