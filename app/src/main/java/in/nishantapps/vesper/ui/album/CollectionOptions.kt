package `in`.nishantapps.vesper.ui.album

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.data.catalog.YouTubeWatchEndpoint
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.playlists.PlaylistSort
import `in`.nishantapps.vesper.ui.playlists.applyTo
import `in`.nishantapps.vesper.ui.playlists.collectionLabel
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun collectionMetadata(record:Record):String = buildList {
    record.artist.takeIf { it.isNotBlank() }?.let(::add)
    if(record.tracks.isNotEmpty()) {
        add(record.tracks.size.toString()+(if(record.tracks.size==1)" song" else " songs"))
        if(record.tracks.all { it.seconds>0 }) {
            val seconds=record.tracks.sumOf { it.seconds.toLong() }
            val hours=seconds/3600
            val mins=seconds%3600/60
            add(when {
                hours>0 -> hours.toString()+" hr "+mins+" min"
                mins>0 -> mins.toString()+" min"
                else -> seconds.toString()+" sec"
            })
        }
    }
}.joinToString(" · ")

@Composable
internal fun CollectionOptionsSheet(m:RoomModel,record:Record,sort:PlaylistSort,
    onOpen:(String)->Unit,onClose:()->Unit,onCover:()->Unit) {
    val native=record.isNativePlaylist
    val playlist=native || record.remoteKind==YouTubeKind.PLAYLIST || record.isGeneratedMix
    val ordered=remember(record,sort) { record.copy(tracks=sort.applyTo(record.tracks)) }
    // Prefer the collection's actual radio action. Custom playlists can seed a mix from an online song.
    val mix=record.remoteRadioEndpoint ?: record.tracks.firstOrNull { it.isRemoteTrack }
        ?.id?.removePrefix("yt-track-")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
        ?.let { YouTubeWatchEndpoint(videoId=it) }
    Column(Modifier.fillMaxWidth().padding(bottom=12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=12.dp,top=4.dp,bottom=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(record.title,color=Ink,fontWeight=FontWeight.SemiBold,fontSize=20.sp,
                    lineHeight=24.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(collectionMetadata(record),color=Muted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            SongHeaderIcon(RecordIcons.Close,stringResource(R.string.ui_close_options),Ink,onClose)
        }
        HorizontalDivider(Modifier.padding(horizontal=20.dp),color=Ink.copy(alpha=.1f))
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=5.dp)) {
            if(record.tracks.isNotEmpty()) {
                SongAction(RecordIcons.ListView,stringResource(R.string.ui_sort)+sort.collectionLabel(native),
                    trailing={Icon(RecordIcons.Chevron,null,tint=Muted,modifier=Modifier.size(18.dp))}){onOpen("Collection sort")}
                SongAction(RecordIcons.Search,if(playlist)stringResource(R.string.ui_find_in_playlist) else stringResource(R.string.ui_find_in_album)){onOpen("Find in collection")}
            }
            if(mix!=null)SongAction(RecordIcons.Radio,stringResource(R.string.ui_start_mix)){onClose();m.playRemoteEndpoint(mix)}
            if(record.tracks.isNotEmpty()) {
                SongAction(RecordIcons.PlayNext,stringResource(R.string.ui_play_next)){onClose();m.enqueueCollection(ordered,true)}
                SongAction(RecordIcons.QueueAdd,stringResource(R.string.ui_add_to_queue)){onClose();m.enqueueCollection(ordered,false)}
            }
            if(!record.isGeneratedMix) {
                SongAction(RecordIcons.Bookmark,if(m.isPinned(record))stringResource(R.string.ui_remove_from_speed_dial_3369c672f) else stringResource(R.string.ui_pin_to_speed_dial_103a50be7)){
                    onClose();m.toggleSpeedDial(record)
                }
            }
            if(native) {
                HorizontalDivider(Modifier.padding(vertical=6.dp),color=Ink.copy(alpha=.08f))
                SongAction(RecordIcons.Add,stringResource(R.string.ui_add_songs)){onOpen("Playlist songs")}
                SongAction(RecordIcons.Queue,stringResource(R.string.ui_manage_songs)){onOpen("Manage playlist songs")}
                SongAction(RecordIcons.Settings,stringResource(R.string.ui_edit_name_and_description)){onOpen("Edit playlist")}
                SongAction(RecordIcons.Image,stringResource(R.string.ui_change_cover_artwork),action=onCover)
                SongAction(RecordIcons.Share,stringResource(R.string.ui_export_playlist)){onOpen("Export playlist")}
                if(m.canRefreshPlaylist(record.id))SongAction(RecordIcons.Sync,stringResource(R.string.ui_sync_new_songs),enabled=!m.playlistSyncBusy){
                    onClose();m.refreshLinkedPlaylist(record.id)
                }
                SongAction(RecordIcons.Close,stringResource(R.string.ui_delete_playlist_3fef62169),destructive=true){onOpen("Delete playlist")}
            } else {
                if(record.isGeneratedMix)SongAction(RecordIcons.PlaylistAdd,stringResource(R.string.ui_save_as_playlist)){onClose();m.saveMix(record)}
                else {
                    SongAction(if(record.id in m.liked)RecordIcons.HeartFilled else RecordIcons.Heart,
                        if(record.id in m.liked)stringResource(R.string.ui_remove_from_your_shelf) else stringResource(R.string.ui_save_to_your_shelf)){onClose();m.toggleLike(record)}
                    if(record.remoteKind==YouTubeKind.PLAYLIST)SongAction(RecordIcons.Sync,stringResource(R.string.ui_sync_to_vesper),enabled=!m.playlistSyncBusy){
                        onClose();m.syncYoutubePlaylist(record)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical=6.dp),color=Ink.copy(alpha=.08f))
            SongAction(RecordIcons.Info,stringResource(R.string.ui_help_and_feedback)){onOpen("Feedback")}
        }
    }
}

@Composable
internal fun CollectionFindSheet(m:RoomModel,record:Record,sort:PlaylistSort,onClose:()->Unit) {
    var query by remember(record.id) { mutableStateOf("") }
    val tracks=remember(record.tracks,sort){sort.applyTo(record.tracks)}
    val ordered=remember(record,tracks){record.copy(tracks=tracks)}
    val matches=remember(tracks,query) {
        tracks.withIndex().filter { (_,t) ->
            query.isBlank() || t.title.contains(query.trim(),ignoreCase=true) ||
                (t.artist ?: record.artist).contains(query.trim(),ignoreCase=true)
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max=540.dp).padding(start=20.dp,end=20.dp,bottom=14.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_find_in_collection),Modifier.weight(1f),color=Ink,fontSize=20.sp,fontWeight=FontWeight.SemiBold)
            SongHeaderIcon(RecordIcons.Close,stringResource(R.string.ui_close_search),Ink,onClose)
        }
        GlassTextField(query,{query=it.take(200)},Modifier.fillMaxWidth(),singleLine=true,
            placeholder={Text(stringResource(R.string.ui_search_songs))},leadingIcon={Icon(RecordIcons.Search,null)},
            trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(RecordIcons.Close,stringResource(R.string.ui_clear_search))}})
        if(matches.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            Text(stringResource(R.string.ui_no_matching_songs),color=Muted)
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(matches,key={it.index}) { (index,track) ->
                CollectionTrackRow(m,record,track,index,onPlay={onClose();m.play(ordered,index)})
                HorizontalDivider(color=Ink.copy(alpha=.055f))
            }
        }
    }
}
