package `in`.nishantapps.vesper.ui.components

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.insights.SessionMood
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import `in`.nishantapps.vesper.ui.localization.uiText
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.songClickable(m:RoomModel,record:Record,track:Track?=null,onClick:()->Unit):Modifier {
    val target=track ?: record.tracks.firstOrNull()?.takeIf { record.playsDirectlyOnTap() }
    return if(target==null) adaptiveFocusOutline().clickable(onClick=onClick) else adaptiveFocusOutline().combinedClickable(
        onClick=onClick,onLongClick={m.openSongMenu(record,target)},onLongClickLabel="Song options")
}

@Composable
internal fun SongMenuContent(m:RoomModel,target:SongMenuTarget,dismiss:()->Unit,onPlaylist:((SongMenuTarget)->Unit)?=null,onShareClip:((Record)->Unit)?=null) {
    val song=target.song
    val current=m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==target.track.id
    val liked=song.id in m.liked
    val seconds=if(current && m.duration>0)m.duration/1000 else target.track.seconds.toLong()
    val length=if(seconds>0)" · %d:%02d".format(seconds/60,seconds%60) else ""
    var links by remember(target){mutableStateOf(target.track.destinationsIn(target.record))}
    var loadingLinks by remember(target){mutableStateOf(target.track.isRemoteTrack)}
    var chooseArtist by remember(target){mutableStateOf(false)}
    var chooseMood by remember(target){mutableStateOf(false)}
    LaunchedEffect(target) {
        try { links=m.resolveSongDestinations(target) }
        finally { loadingLinks=false }
    }
    var timer by remember(target.track.id){mutableStateOf(false)}
    var dismissQueue by remember(target.track.id){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().padding(bottom=12.dp)) {
        // Fixed artwork header. Everything below scrolls independently.
        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=12.dp,top=6.dp,bottom=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Cover(song,Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)),description=null)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(song.title,color=Ink,fontSize=19.sp,lineHeight=23.sp,fontWeight=FontWeight.SemiBold,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(song.artist+length,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                SongHeaderIcon(if(liked)SongMenuIcons.HeartFilled else SongMenuIcons.Heart,
                    if(liked)stringResource(R.string.ui_unlike_song) else stringResource(R.string.ui_like_song),if(liked)Accent else Ink){m.toggleLike(song)}
                SongHeaderIcon(SongMenuIcons.Close,stringResource(R.string.ui_close_song_options),Muted,dismiss)
            }
        }
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(horizontal=20.dp)) {
            // No nested glass cards: a single lightweight, icon-first action strip.
            Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                SongShortcut(SongMenuIcons.PlayNext,stringResource(R.string.ui_play_next),Modifier.weight(1f)) { dismiss();m.enqueueSong(target,true) }
                if(onPlaylist!=null)SongShortcut(SongMenuIcons.Playlist,stringResource(R.string.ui_save_to_playlist),Modifier.weight(1f),shortLabel=stringResource(R.string.ui_playlist)) { onPlaylist(target) }
                if(onShareClip!=null)SongShortcut(SongMenuIcons.Share,stringResource(R.string.ui_share),Modifier.weight(1f)) { onShareClip(song) }
            }
            SongMenuGap()
            if(!current)SongAction(SongMenuIcons.Play,stringResource(R.string.ui_play_now)) { dismiss();m.play(song) }
            SongAction(SongMenuIcons.QueueAdd,stringResource(R.string.ui_add_to_queue)) { dismiss();m.enqueueSong(target,false) }
            SongMenuGap()
            SongAction(if(liked)SongMenuIcons.Saved else SongMenuIcons.Save,if(liked)stringResource(R.string.ui_remove_from_library) else stringResource(R.string.ui_save_to_library)) { m.toggleLike(song);dismiss() }
            if(target.record.isNativePlaylist && m.nativePlaylists.any { playlist ->
                    playlist.id==target.record.id && playlist.tracks.any { it.id==target.track.id }
                }) {
                SongAction(RecordIcons.Close,stringResource(R.string.ui_remove_from_this_playlist)) {
                    m.removePlaylistSong(target.record.id,target.track.id);dismiss()
                }
            }
            if(FeatureFlags.DOWNLOADS) {
                val downloaded=song.id in m.downloadedIds || song.id in m.downloadedSourceIds
                if(downloaded) {
                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=4.dp,vertical=9.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        val green=Color(0xff72e8a3)
                        Box(Modifier.size(28.dp).clip(CircleShape)
                            .background(Brush.verticalGradient(listOf(green.copy(alpha=.28f),green.copy(alpha=.08f))))
                            .border(1.dp,green.copy(alpha=.55f),CircleShape).glass(14,.65f),
                            contentAlignment=Alignment.Center) {
                            Icon(RecordIcons.Done,null,Modifier.size(19.dp),tint=green)
                        }
                        Spacer(Modifier.width(12.dp))
                        val appDownload=song.id in m.appDownloadedIds || target.track.isRemoteTrack && song.id in m.downloadedSourceIds
                        Text(if(appDownload)stringResource(R.string.ui_downloaded) else stringResource(R.string.ui_saved_device_copy),color=Ink,fontSize=15.sp,modifier=Modifier.weight(1f))
                        IconButton(onClick={m.removeSongDownload(song)}){Icon(RecordIcons.Close,if(appDownload)stringResource(R.string.ui_remove_download) else stringResource(R.string.ui_remove_saved_copy),tint=Muted)}
                    }
                } else if(m.downloadProgress?.sourceKey==song.id) {
                    val activeTask=m.downloadTasks.firstOrNull{it.source==song.id || it.id==m.downloadProgress?.taskId}
                    val paused=activeTask?.paused==true
                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp),contentAlignment=Alignment.Center){CircularProgressIndicator(Modifier.size(23.dp),strokeWidth=2.dp,color=Accent)}
                        Spacer(Modifier.width(12.dp))
                        Text((if(paused)stringResource(R.string.ui_paused_bcc7daa0c) else stringResource(R.string.ui_downloading_040d0d9ad))+(m.downloadProgress?.fraction?.let{" ${(it*100).toInt()}%"} ?: ""),
                            color=Ink,fontSize=15.sp,modifier=Modifier.weight(1f))
                        IconButton(onClick={
                            val id=activeTask?.id ?: return@IconButton
                            if(paused)m.resumeDownload(id) else m.pauseDownload(id)
                        }){Icon(if(paused)RecordIcons.Play else RecordIcons.Pause,if(paused)stringResource(R.string.ui_resume_download) else stringResource(R.string.ui_pause_download),tint=Muted)}
                        IconButton(onClick={activeTask?.id?.let(m::cancelQueuedDownload) ?: m.cancelDownload()}){
                            Icon(RecordIcons.Close,stringResource(R.string.ui_cancel_download),tint=Muted)
                        }
                    }
                } else if(m.pendingDownloads.any{it.id==song.id}) {
                    val queued=m.downloadTasks.firstOrNull{it.source==song.id}
                    val waiting=queued?.let{it.paused || it.wifiHold}==true
                    SongAction(if(waiting)RecordIcons.Play else RecordIcons.Close,
                        if(waiting)stringResource(R.string.ui_paused_resume) else stringResource(R.string.ui_queued_cancel)) {
                        if(waiting)queued?.let{m.resumeDownload(it.id)} else m.cancelQueuedDownload(song.id)
                    }
                } else if(target.track.isRemoteTrack)SongAction(SongMenuIcons.Download,stringResource(R.string.ui_download)){m.saveOfflineCopy(song)}
                if(!downloaded && m.failedDownloads.any{it.id==song.id})m.downloadError?.let { Text(it,color=Muted,fontSize=12.sp,modifier=Modifier.padding(start=49.dp)) }
            }
            SongAction(SongMenuIcons.Pin,if(m.isPinned(song))stringResource(R.string.ui_remove_from_speed_dial) else stringResource(R.string.ui_pin_to_speed_dial)){m.toggleSpeedDial(song);dismiss()}
            val moodArrow by animateFloatAsState(if(chooseMood)180f else 0f,tween(240,easing=FastOutSlowInEasing),label="mood arrow")
            SongAction(SongMenuIcons.Mood,stringResource(R.string.ui_mood_tags),trailing={Icon(RecordIcons.Down,null,Modifier.size(19.dp).rotate(moodArrow),tint=Muted)}){chooseMood=!chooseMood}
            AnimatedVisibility(chooseMood,enter=expandVertically(animationSpec=tween(280,easing=FastOutSlowInEasing))+fadeIn(tween(200)),exit=shrinkVertically(animationSpec=tween(240,easing=FastOutSlowInEasing))+fadeOut(tween(160))) {
                Column(Modifier.fillMaxWidth().padding(start=42.dp,bottom=8.dp)) {
                    SessionMood.entries.chunked(2).forEach { pair ->
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            pair.forEach{mood->FilterChip(selected=mood in m.moodsFor(song),
                                onClick={m.toggleMood(song,mood)},label={Text(uiText(mood.label))})}
                        }
                    }
                    Text(stringResource(R.string.ui_choose_how_this_song_fits_your_listening_sessions),fontSize=11.sp,color=Muted)
                }
            }
            if(links.album!=null || links.artists.isNotEmpty() || loadingLinks)SongMenuGap()
            links.album?.let { album -> SongAction(SongMenuIcons.Album,stringResource(R.string.ui_go_to_album)){dismiss();m.open(album.asRecord())} }
            if(links.artists.isNotEmpty()) {
                val expandable=links.artists.size>1
                val arrowRotation by animateFloatAsState(if(chooseArtist)180f else 0f,
                    tween(280,easing=FastOutSlowInEasing),label="artist expansion")
                SongAction(SongMenuIcons.Artist,stringResource(R.string.ui_go_to_artist),trailing=if(expandable) {
                    { Icon(RecordIcons.Down,if(chooseArtist)stringResource(R.string.ui_collapse_artists) else stringResource(R.string.ui_expand_artists),
                        Modifier.size(21.dp).rotate(arrowRotation),tint=Muted) }
                } else null) {
                    if(!expandable){dismiss();m.open(links.artists.single().asRecord())}
                    else chooseArtist=!chooseArtist
                }
                AnimatedVisibility(visible=chooseArtist && expandable,
                    enter=expandVertically(expandFrom=Alignment.Top,animationSpec=tween(320,easing=FastOutSlowInEasing))+
                        fadeIn(tween(220,delayMillis=40)),
                    exit=shrinkVertically(shrinkTowards=Alignment.Top,animationSpec=tween(280,easing=FastOutSlowInEasing))+
                        fadeOut(tween(150))) {
                    Column(Modifier.fillMaxWidth()) {
                        links.artists.forEach { artist ->
                            key(artist.id) {
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable { dismiss();m.open(artist.asRecord()) }
                                    .padding(start=48.dp,end=4.dp,top=14.dp,bottom=14.dp),
                                    verticalAlignment=Alignment.CenterVertically) {
                                    Text(artist.title,color=Ink,fontSize=15.sp,modifier=Modifier.weight(1f))
                                    Icon(RecordIcons.Chevron,null,Modifier.size(18.dp),tint=Muted)
                                }
                            }
                        }
                    }
                }
            }
            if(loadingLinks && (links.album==null || links.artists.isEmpty())) {
                Row(Modifier.padding(horizontal=4.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp,color=Muted)
                    Spacer(Modifier.width(12.dp));Text(stringResource(R.string.ui_finding_album_and_artists),color=Muted,fontSize=13.sp)
                }
            }
            if(current) {
                SongMenuGap()
                SongAction(SongMenuIcons.Dismiss,stringResource(R.string.ui_dismiss_queue),destructive=true,
                    trailing={Icon(RecordIcons.Down,null,Modifier.size(19.dp).rotate(if(dismissQueue)180f else 0f),tint=Muted)}){dismissQueue=!dismissQueue;timer=false}
                AnimatedVisibility(dismissQueue,enter=expandVertically(tween(250))+fadeIn(tween(180)),
                    exit=shrinkVertically(tween(220))+fadeOut(tween(140))) {
                    Column(Modifier.fillMaxWidth().padding(start=42.dp,bottom=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.ui_stop_playback_and_clear_the_current_queue),color=Muted,fontSize=13.sp)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            GlassActionButton(onClick={dismissQueue=false},modifier=Modifier.weight(1f)){Text(stringResource(R.string.ui_cancel))}
                            GlassActionButton(onClick={dismiss();m.dismissPlayback()},modifier=Modifier.weight(1f)){Text(stringResource(R.string.ui_dismiss))}
                        }
                    }
                }
                if(FeatureFlags.SLEEP_TIMER) {
                    SongAction(SongMenuIcons.Sleep,if(m.sleepSeconds>0)stringResource(R.string.ui_sleep_timer_valuem_values , (m.sleepSeconds/60).toString(), (m.sleepSeconds%60).toString()) else stringResource(R.string.ui_sleep_timer)){timer=!timer;dismissQueue=false}
                    if(timer) {
                        Row(Modifier.fillMaxWidth().padding(start=42.dp,bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            listOf(15,30,60).forEach { minutes ->
                                GlassActionButton(onClick={m.startSleepTimer(minutes);dismiss()},modifier=Modifier.weight(1f)){Text(stringResource(R.string.ui_valuem , (minutes).toString()))}
                            }
                        }
                        if(m.sleepSeconds>0)SongAction(RecordIcons.Close,stringResource(R.string.ui_cancel_timer)){m.startSleepTimer(0);timer=false}
                    }
                }
            }
        }
    }
}

@Composable
private fun SongMenuGap() {
    Spacer(Modifier.height(7.dp))
    HorizontalDivider(Modifier.padding(start=44.dp),color=Ink.copy(alpha=.075f))
    Spacer(Modifier.height(7.dp))
}

@Composable
internal fun SongHeaderIcon(icon:ImageVector,label:String,tint:Color,action:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed).88f else 1f,spring(dampingRatio=.8f,stiffness=500f),label="menu header press")
    val description=uiText(label)
    Box(Modifier.size(44.dp).adaptiveFocusOutline(22).clip(CircleShape)
        .background(Ink.copy(alpha=if(pressed).07f else 0f))
        .semantics{contentDescription=description}
        .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=action),
        contentAlignment=Alignment.Center) {
        Box(Modifier.size(24.dp).graphicsLayer{scaleX=scale;scaleY=scale}) {
            Crossfade(icon,animationSpec=tween(160),label="menu header icon"){glyph->
                Icon(glyph,null,Modifier.fillMaxSize(),tint=tint)
            }
        }
    }
}

@Composable
private fun SongShortcut(icon:ImageVector,label:String,modifier:Modifier=Modifier,shortLabel:String=label,action:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,spring(dampingRatio=.8f,stiffness=450f),label="song shortcut press")
    val description=uiText(label)
    Column(modifier.heightIn(min=68.dp).adaptiveFocusOutline(18).clip(RoundedCornerShape(18.dp))
        .background(Ink.copy(alpha=.08f*amount))
        .semantics{contentDescription=description}
        .clickable(interactionSource=interaction,indication=null,onClick=action,role=Role.Button)
        .padding(horizontal=4.dp,vertical=10.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Icon(icon,null,Modifier.size(28.dp).graphicsLayer{scaleX=1f-.10f*amount;scaleY=scaleX},tint=Ink)
        Text(uiText(shortLabel),color=Muted,fontSize=12.sp,fontWeight=FontWeight.Medium,textAlign=TextAlign.Center,
            modifier=Modifier.clearAndSetSemantics{},maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SongAction(icon:ImageVector,label:String,enabled:Boolean=true,trailing:(@Composable ()->Unit)?=null,
    destructive:Boolean=false,action:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,spring(dampingRatio=.85f,stiffness=450f),label="song action press")
    val tone=if(destructive)Color(0xffe7a49d) else Ink
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).adaptiveFocusOutline(12).clip(RoundedCornerShape(12.dp))
        .background(Ink.copy(alpha=.065f*amount))
        .clickable(enabled=enabled,interactionSource=interaction,indication=null,onClick=action,role=Role.Button)
        .padding(horizontal=4.dp,vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(28.dp),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(24.dp).graphicsLayer{scaleX=1f-.075f*amount;scaleY=scaleX},
                tint=tone.copy(alpha=if(enabled)1f else .45f))
        }
        Spacer(Modifier.width(12.dp))
        Text(uiText(label),color=tone.copy(alpha=if(enabled)1f else .45f),fontSize=15.sp,
            fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f))
        trailing?.invoke()
    }
}
