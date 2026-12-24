package `in`.nishantapps.vesper.ui.album

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.ui.adaptive.LocalAdaptiveLayout
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.navigation.*
import `in`.nishantapps.vesper.ui.playlists.PlaylistSort
import `in`.nishantapps.vesper.ui.playlists.applyTo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
private fun DetailHeader(m:RoomModel,more:(()->Unit)?=null) {
    Box(Modifier.fillMaxWidth().height(53.dp)) {
        GlassIcon(RecordIcons.Down,stringResource(R.string.ui_go_back),Modifier.align(Alignment.CenterStart),onClick=m::back)
        if(more!=null)GlassIcon(RecordIcons.More,stringResource(R.string.ui_more_options),Modifier.align(Alignment.CenterEnd),onClick=more)
    }
}
@Composable
internal fun LoadingScreen(m:RoomModel,artHandoff:Modifier) {
    val r=m.selected ?: return
    val anim=remember { Animatable(0f) }
    LaunchedEffect(r.id) {anim.animateTo(1f,tween(1850,easing=CubicBezierEasing(.22f,.72f,.22f,1f)))}
    Column(Modifier.fillMaxSize().padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        DetailHeader(m)
        Spacer(Modifier.weight(.7f))
        Eyebrow((r.title+" / "+r.artist).uppercase(),Ink)
        Spacer(Modifier.height(30.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.12f),contentAlignment=Alignment.Center) {
            val movement=((anim.value-.17f)/.83f).coerceIn(0f,1f)
            Vinyl(r,true,Modifier.size(maxWidth*.63f).offset(x=60.dp*movement,y=(-36).dp*movement))
            Cover(r,Modifier.size(maxWidth*.635f).offset(x=(-50).dp*movement,y=35.dp*movement).then(artHandoff).clip(RoundedCornerShape(8.dp)))
        }
        Spacer(Modifier.height(21.dp));Headline(stringResource(R.string.ui_loading_album),34)
        Spacer(Modifier.height(25.dp))
        Box(Modifier.width(128.dp).height(30.dp).glass(15).padding(4.dp)){
            Box(Modifier.offset(x=78.dp*anim.value).width(42.dp).fillMaxHeight().glass(12,1.6f).background(Accent.copy(alpha=.14f)))
        }
        Spacer(Modifier.height(13.dp));Eyebrow(stringResource(R.string.ui_fetching_album_details),Muted)
        Spacer(Modifier.weight(1f))
    }
}
private fun Modifier.albumScrollFade(scroll: LazyListState): Modifier =
    this.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = min(52.dp.toPx(), size.height * .24f)
            if (fade > 0f) {
                val top = if (scroll.firstVisibleItemIndex > 0) 1f else (scroll.firstVisibleItemScrollOffset / fade).coerceIn(0f, 1f)
                val info = scroll.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                val bottom = when {
                    !scroll.canScrollForward -> 0f
                    last == null || last.index < info.totalItemsCount - 1 -> 1f
                    else -> ((last.offset + last.size - info.viewportEndOffset) / fade).coerceIn(0f, 1f)
                }
                if (top > 0f || bottom > 0f) {
                    val edge = fade / size.height
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 1f - top),
                            edge to Color.Black,
                            (1f - edge) to Color.Black,
                            1f to Color.Black.copy(alpha = 1f - bottom),
                            startY = 0f,
                            endY = size.height
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
        }

@Composable
internal fun AlbumScreen(m:RoomModel,more:(String)->Unit,bottomClearance:Dp,playlistSort:PlaylistSort=PlaylistSort.MANUAL) {
    val r=m.selected ?: return
    val native=r.isNativePlaylist
    val playlist=if(native)m.nativePlaylists.firstOrNull { it.id==r.id } else null
    val tracks=remember(r.tracks,playlistSort) { playlistSort.applyTo(r.tracks) }
    val playbackRecord=if(tracks!=r.tracks)r.copy(tracks=tracks) else r
    val canDownload=FeatureFlags.DOWNLOADS && r.tracks.isNotEmpty() &&
        r.remoteKind!=YouTubeKind.ARTIST && (!native || r.hasRemoteTracks)
    val scroll=key(r.id) { rememberLazyListState() }
    LaunchedEffect(r.id,r.tracks,m.youtubeAccountRevision,m.screen) {
        if(m.screen==Screen.ALBUM)m.prefetchAlbumQualities(r)
    }
    val layout=LocalAdaptiveLayout.current
    val header:@Composable ()->Unit={
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(layout.short)8.dp else 14.dp)) {
        Row(Modifier.fillMaxWidth().height(53.dp),verticalAlignment=Alignment.CenterVertically) {
            BannerGlassIcon(RecordIcons.Down,stringResource(R.string.ui_go_back),onClick=m::back)
            Spacer(Modifier.weight(1f))
            if(native) {
                BannerGlassIcon(RecordIcons.Search,stringResource(R.string.ui_search_and_manage_playlist)){more("Manage playlist songs")}
                Spacer(Modifier.width(8.dp))
            }
            BannerGlassIcon(RecordIcons.More,stringResource(R.string.ui_more_options)){more(if(native)"Playlist options" else "Album options")}
        }
        Spacer(Modifier.height(if(layout.short)12.dp else if(layout.compact)48.dp else 100.dp))
        Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
            val titleSize=if(layout.compact || layout.short)28 else 43
            Text(r.title,color=Ink,fontSize=titleSize.sp,fontWeight=FontWeight.Light,
                letterSpacing=(-1.6).sp,lineHeight=(titleSize+2).sp,
                maxLines=if(layout.short)2 else 3,overflow=TextOverflow.Ellipsis)
            Text(if(native) r.tracks.size.toString()+(if(r.tracks.size==1)stringResource(R.string.ui_song) else stringResource(R.string.ui_songs_9de65e3b2)) else r.artist,
                fontSize=if(layout.compact)14.sp else 18.sp,color=Muted)
            playlist?.description?.takeIf { !layout.short && it.isNotBlank() }?.let { description ->
                Text(description,color=Muted,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val actionCount=if(canDownload)4 else 3
            val gap=if(layout.compact)4 else 8
            val actionSize=((maxWidth.value-(actionCount-1)*gap)/actionCount).toInt().coerceIn(32,54)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                BannerGlassIcon(RecordIcons.Play,if(native)stringResource(R.string.ui_play_playlist) else stringResource(R.string.ui_play_album),size=actionSize,selected=true){
                    if(!native || tracks.isNotEmpty())m.play(playbackRecord)
                    else m.message=appText(R.string.ui_add_songs_to_this_playlist_first)
                }
                Spacer(Modifier.width(if(layout.compact)4.dp else 14.dp))
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement=Arrangement.spacedBy(gap.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(canDownload) {
                        BannerGlassIcon(RecordIcons.Download,stringResource(R.string.ui_download_collection),size=actionSize){m.downloadCollection(r)}
                    }
                    if(native)BannerGlassIcon(RecordIcons.Add,stringResource(R.string.ui_add_songs),size=actionSize){more("Playlist songs")}
                    else BannerGlassIcon(RecordIcons.Heart,stringResource(R.string.ui_save_record),size=actionSize,selected=r.id in m.liked){m.toggleLike(r)}
                    BannerGlassIcon(RecordIcons.Shuffle,if(native)stringResource(R.string.ui_shuffle_playlist) else stringResource(R.string.ui_shuffle_album),size=actionSize){
                        if(!native || tracks.isNotEmpty()) {
                            r.remoteShuffleEndpoint?.let { m.playRemoteEndpoint(it,r) }
                                ?: m.play(playbackRecord,if(tracks.size>1)tracks.indices.random() else 0,true)
                        } else m.message=appText(R.string.ui_add_songs_to_this_playlist_first)
                    }
                }
            }
        }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=if(layout.compact)8.dp else 20.dp),
        verticalArrangement=Arrangement.spacedBy(if(layout.short)6.dp else 14.dp)) {
        if(!layout.short)header()
        // Short windows scroll the complete header with the tracks.
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().then(if(layout.short)Modifier else Modifier.albumScrollFade(scroll)), state=scroll,
            contentPadding=PaddingValues(bottom=bottomClearance+12.dp)
        ) {
            if(layout.short)item(key="album-header"){header()}
            items(tracks.size, key={ index -> tracks[index].id + "-" + index }) { index ->
                val t = tracks[index]
                Column {
                CollectionTrackRow(m,r,t,index,onPlay={m.play(playbackRecord,index)})
                if(index < tracks.lastIndex) HorizontalDivider(color=Ink.copy(alpha=.055f))
                }
            }
            r.remoteSections.forEach { section ->
                item(key = "section-${section.title}") {
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
                        Text(section.title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                        section.more?.let { endpoint ->
                            GlassActionButton(onClick = { m.openBrowse(endpoint, section.title) }) { Text(stringResource(R.string.ui_see_all)) }
                        }
                    }
                }
                items(section.records, key = { it.id }) { item ->
                    Row(Modifier.fillMaxWidth().height(64.dp).songClickable(m,item) {
                        if (item.remoteKind == YouTubeKind.SONG) m.play(item) else m.open(item)
                    }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(item, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(item.title, color = Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(item.artist, color = Muted, fontSize = 11.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                item.tracks.firstOrNull()?.let { track -> QualityBadges(m, track) }
                            }
                        }
                        Icon(RecordIcons.Chevron, null, tint = Muted)
                    }
                }
            }
            if(native && tracks.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.ui_no_songs_yet),color=Muted,fontSize=14.sp)
                    GlassActionButton(onClick={more("Playlist songs")}) { Text(stringResource(R.string.ui_add_songs)) }
                }
            } else if(r.remoteKind!=null && r.tracks.isEmpty()) item {
                Text(stringResource(R.string.ui_no_tracks_available),color=Muted,fontSize=13.sp)
            }
        }
        if(!layout.short)Spacer(Modifier.height(8.dp))
    }
}

@Composable
internal fun CollectionTrackRow(m:RoomModel,record:Record,track:Track,index:Int,onPlay:()->Unit) {
    Row(Modifier.fillMaxWidth().height(53.dp).songClickable(m,record,track,onClick=onPlay),verticalAlignment=Alignment.CenterVertically) {
                    Text((index+1).toString().padStart(2,'0'),modifier=Modifier.width(34.dp),fontSize=12.sp,color=Accent)
                    Column(Modifier.weight(1f)){Text(track.title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(track.artist?.takeIf { it.isNotBlank() } ?: record.artist,fontSize=11.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,
                                modifier=Modifier.weight(1f,fill=false))
                            QualityBadges(m,track)
                        }
                    }
                    IconButton(onClick={m.openSongMenu(record,track)}){Icon(RecordIcons.More,stringResource(R.string.ui_track_options),tint=Muted)}
                }
}
