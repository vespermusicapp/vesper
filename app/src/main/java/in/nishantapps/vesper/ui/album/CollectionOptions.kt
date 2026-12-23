package `in`.nishantapps.vesper.ui.album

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
            SongHeaderIcon(RecordIcons.Close,"Close options",Ink,onClose)
        }
        HorizontalDivider(Modifier.padding(horizontal=20.dp),color=Ink.copy(alpha=.1f))
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=5.dp)) {
            if(record.tracks.isNotEmpty()) {
                SongAction(RecordIcons.ListView,"Sort: "+sort.collectionLabel(native),
                    trailing={Icon(RecordIcons.Chevron,null,tint=Muted,modifier=Modifier.size(18.dp))}){onOpen("Collection sort")}
                SongAction(RecordIcons.Search,if(playlist)"Find in playlist" else "Find in album"){onOpen("Find in collection")}
            }
            if(mix!=null)SongAction(RecordIcons.Radio,"Start mix"){onClose();m.playRemoteEndpoint(mix)}
            if(record.tracks.isNotEmpty()) {
                SongAction(RecordIcons.PlayNext,"Play next"){onClose();m.enqueueCollection(ordered,true)}
                SongAction(RecordIcons.QueueAdd,"Add to queue"){onClose();m.enqueueCollection(ordered,false)}
            }
            if(!record.isGeneratedMix) {
                SongAction(RecordIcons.Bookmark,if(m.isPinned(record))"Remove from speed dial" else "Pin to speed dial"){
                    onClose();m.toggleSpeedDial(record)
                }
            }
            if(native) {
                HorizontalDivider(Modifier.padding(vertical=6.dp),color=Ink.copy(alpha=.08f))
                SongAction(RecordIcons.Add,"Add songs"){onOpen("Playlist songs")}
                SongAction(RecordIcons.Queue,"Manage songs"){onOpen("Manage playlist songs")}
                SongAction(RecordIcons.Settings,"Edit name and description"){onOpen("Edit playlist")}
                SongAction(RecordIcons.Image,"Change cover artwork",action=onCover)
                SongAction(RecordIcons.Share,"Export playlist"){onOpen("Export playlist")}
                if(m.canRefreshPlaylist(record.id))SongAction(RecordIcons.Sync,"Sync new songs",enabled=!m.playlistSyncBusy){
                    onClose();m.refreshLinkedPlaylist(record.id)
                }
                SongAction(RecordIcons.Close,"Delete playlist",destructive=true){onOpen("Delete playlist")}
            } else {
                if(record.isGeneratedMix)SongAction(RecordIcons.PlaylistAdd,"Save as playlist"){onClose();m.saveMix(record)}
                else {
                    SongAction(if(record.id in m.liked)RecordIcons.HeartFilled else RecordIcons.Heart,
                        if(record.id in m.liked)"Remove from your shelf" else "Save to your shelf"){onClose();m.toggleLike(record)}
                    if(record.remoteKind==YouTubeKind.PLAYLIST)SongAction(RecordIcons.Sync,"Sync to Vesper",enabled=!m.playlistSyncBusy){
                        onClose();m.syncYoutubePlaylist(record)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical=6.dp),color=Ink.copy(alpha=.08f))
            SongAction(RecordIcons.Info,"Help and feedback"){onOpen("Feedback")}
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
            Text("Find in collection",Modifier.weight(1f),color=Ink,fontSize=20.sp,fontWeight=FontWeight.SemiBold)
            SongHeaderIcon(RecordIcons.Close,"Close search",Ink,onClose)
        }
        GlassTextField(query,{query=it.take(200)},Modifier.fillMaxWidth(),singleLine=true,
            placeholder={Text("Search songs")},leadingIcon={Icon(RecordIcons.Search,null)},
            trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){Icon(RecordIcons.Close,"Clear search")}})
        if(matches.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            Text("No matching songs",color=Muted)
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(matches,key={it.index}) { (index,track) ->
                CollectionTrackRow(m,record,track,index,onPlay={onClose();m.play(ordered,index)})
                HorizontalDivider(color=Ink.copy(alpha=.055f))
            }
        }
    }
}
