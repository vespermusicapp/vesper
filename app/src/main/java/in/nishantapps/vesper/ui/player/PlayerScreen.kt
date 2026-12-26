package `in`.nishantapps.vesper.ui.player

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.localization.uiText


import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.insights.ShuffleChoice
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.adaptive.LocalAdaptiveLayout
import `in`.nishantapps.vesper.ui.onboarding.*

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
import androidx.compose.ui.zIndex
import `in`.nishantapps.vesper.playback.video.VIDEO_REVEAL_MS
import `in`.nishantapps.vesper.playback.video.videoRevealTarget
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.*

/** Shared controls and lyrics transition; only artwork and seeking presentation vary. */
@Composable
internal fun PlayerScreen(m:RoomModel,more:(String)->Unit,artHandoff:Modifier=Modifier,
    metadataHandoff:Modifier=Modifier,qualitySheetOpen:Boolean=false,
    embedded:Boolean=false,active:Boolean=m.screen==Screen.PLAYER,onMinimize:()->Unit={m.back()}) {
    var lyricsMode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val record=m.currentRecord ?: return
    val track=record.tracks.getOrNull(m.trackIndex) ?: return
    val observed by ActiveAudioQuality.current.collectAsState()
    val audio=observed?.takeIf { it.trackId==track.id && it.origin!=PlaybackOrigin.LOCAL }
    val r=record.forQueueTrack(track)
    val layout=m.playerLayout
    val vinyl=layout==PlayerLayout.VINYL
    val immersive=layout==PlayerLayout.IMMERSIVE
    val videoOpen=m.musicVideo.isOpen && m.musicVideo.trackId==track.id
    val showVideo=embedded && videoOpen
    val sameVisual=m.musicVideo.visualTrackId==track.id
    val mountVideo=!embedded && sameVisual && m.musicVideo.visualPlayer!=null
    val revealVideo=videoRevealTarget(videoOpen,m.musicVideo.firstFrameRendered,mountVideo)
    val reveal by animateFloatAsState(if(revealVideo)1f else 0f,
        tween(VIDEO_REVEAL_MS,easing=FastOutSlowInEasing),label="artwork video transition")
    val wantsLyrics=(lyricsMode || immersive || videoOpen) && active
    LaunchedEffect(track.id,m.youtubeAccountRevision,wantsLyrics,active) {
        if(active && r.remoteKind!=null) {
            m.loadRemotePlaybackContext()
            if(wantsLyrics) m.loadTranscript()
        }
    }
    val nativeLoading=m.lyricsLoadingFor(track.id)
    val durationReady=m.duration>0 || track.seconds>0
    LaunchedEffect(wantsLyrics,track.id,m.youtubeAccountRevision,nativeLoading,durationReady) {
        if(wantsLyrics && !nativeLoading && durationReady) m.loadSyncedLyrics()
    }
    LaunchedEffect(wantsLyrics,track.id,m.youtubeAccountRevision,durationReady) {
        if(wantsLyrics && durationReady)m.loadWordLyrics()
        else if(active)m.cancelWordLyricsLookup()
    }
    // Keep the audio layout mounted, including lyric scroll and artwork state.
    // The full-canvas texture mounts behind it before the first visible frame.
    BackHandler(lyricsMode && active && !qualitySheetOpen && !videoOpen) { lyricsMode=false }
    val transition=updateTransition(lyricsMode,label="artwork to lyrics")
    val progress by transition.animateFloat(transitionSpec={tween(460,easing=FastOutSlowInEasing)},label="player layout") { if(it)1f else 0f }
    val smoothState=rememberSmoothProgress(track.id,m)
    val openQuality:()->Unit={more("Playback quality")}
    val seek by rememberUpdatedState<(Float)->Unit>(m::seek)
    // Local scrub preview: no repeated network seeks while turning the record.
    var ringDraft by remember(track.id){mutableStateOf<Float?>(null)}
    var ringRotation by remember(track.id){mutableFloatStateOf(0f)}
    var ringStartRotation by remember(track.id){mutableFloatStateOf(0f)}
    val ringHaptics=rememberSliderHapticTick()
    val previewRing:(Float)->Unit={ value ->
        ringHaptics(ringDraft ?: smoothState.value,value,0f..1f,0)
        if(ringDraft==null)ringStartRotation=ringRotation
        ringRotation+=vinylSeekDelta(ringDraft ?: smoothState.value,value)
        ringDraft=value
    }
    val commitRing:(Float)->Unit={ value ->
        seek(value)
        ringDraft=null
    }
    val cancelRing:()->Unit={
        ringRotation=ringStartRotation
        ringDraft=null
    }

    val artworkAlpha by animateFloatAsState(if(showVideo)0f else 1f,tween(260),label="artwork behind video")

    val gestures=m.playerGestures
    val swipeDirections=remember { setOf(PlayerGesture.NEXT,PlayerGesture.PREVIOUS,PlayerGesture.MINIMIZE) }
    var motion by remember { mutableStateOf(Offset.Zero) }
    var minimizing by remember { mutableStateOf(false) }
    val motionX=animateFloatAsState(motion.x,if(motion.x!=0f)snap() else spring(dampingRatio=.8f,stiffness=Spring.StiffnessMedium),label="player swipe x")
    val motionY=animateFloatAsState(motion.y,if(motion.y!=0f)snap() else spring(dampingRatio=.8f,stiffness=Spring.StiffnessMedium),label="player swipe y")
    var requestedDirection by remember { mutableIntStateOf(1) }
    var requestedTrack by remember { mutableStateOf<String?>(null) }
    var requestedAt by remember { mutableLongStateOf(0L) }
    val direction=remember(track.id){
        if(requestedTrack!=null && requestedTrack!=track.id &&
            android.os.SystemClock.elapsedRealtime()-requestedAt in 0..3000L)requestedDirection else 1
    }
    LaunchedEffect(track.id) { if(requestedTrack!=track.id)requestedTrack=null }
    LaunchedEffect(active) {
        if(active && minimizing) {
            minimizing=false;motion=Offset.Zero
        }
    }
    val reportMotion:(Offset)->Unit={ if(!minimizing)motion=it }
    fun changeSong(next:Boolean,strictPrevious:Boolean=true) {
        requestedDirection=if(next)1 else -1
        requestedTrack=track.id
        requestedAt=android.os.SystemClock.elapsedRealtime()
        if(next)m.next() else if(strictPrevious)m.previousSong() else m.previous()
    }
    fun minimize() {
        if(active && !qualitySheetOpen){minimizing=true;onMinimize()}
    }
    val onGesture:(PlayerGesture)->Unit={ gesture ->
        if(active && !qualitySheetOpen && (!videoOpen || embedded) && m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id) {
            when(gesture) {
                PlayerGesture.NEXT->changeSong(true)
                PlayerGesture.PREVIOUS->changeSong(false)
                PlayerGesture.MINIMIZE->minimize()
                PlayerGesture.LIKE->m.toggleLike(SongMenuTarget(record,track).song)
                else->Unit
            }
        }
    }

    val responsive=LocalAdaptiveLayout.current
    Box(Modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {
        // Once the picture is fully revealed the still-mounted audio screen need not draw.
        alpha=if(mountVideo && reveal>=.999f)0f else 1f
    }) {
    val short=if(embedded)maxHeight<400.dp else maxHeight<480.dp || responsive.short
    val horizontal=if(embedded)14.dp else if(maxWidth<330.dp)16.dp else 22.dp
    val panelCompact=embedded && maxHeight<600.dp
    // Reserve a calm control rhythm on phones without sacrificing short-screen usability.
    val spacious=maxHeight>=620.dp && !responsive.short
    val sectionGap=if(panelCompact)6.dp else if(spacious)12.dp else if(short)4.dp else 10.dp
    val bottomGap=if(embedded)20.dp else if(spacious)16.dp else 6.dp
    val scroll=rememberScrollState()
    val contentHeight=if(short)maxOf(maxHeight,if(embedded)400.dp else 480.dp) else maxHeight
    Column(Modifier.align(Alignment.TopCenter).widthIn(max=560.dp).fillMaxWidth().then(if(short)Modifier.verticalScroll(scroll) else Modifier)
        .height(contentHeight).then(if(embedded)
            Modifier.offset { IntOffset(0,motionY.value.roundToInt()) }
            else Modifier.graphicsLayer { translationY=motionY.value }
        ).padding(horizontal=horizontal).padding(top=if(embedded)8.dp else 0.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(48.dp)) {
            Box(Modifier.fillMaxSize().padding(start=if(embedded)54.dp else 102.dp,end=if(embedded)128.dp else 102.dp)
                .playerGestureSurface(track.id,gestures,swipeDirections,onGesture,animate=false,onDragMotion=reportMotion),
                contentAlignment=Alignment.Center) {
                Box(Modifier.width(30.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                    .background(Ink.copy(alpha=.20f)))
            }
            PlayerAction(if(lyricsMode)RecordIcons.Close else RecordIcons.Down,if(lyricsMode)stringResource(R.string.ui_close_lyrics) else if(embedded)stringResource(R.string.ui_hide_side_player) else stringResource(R.string.ui_minimize_player),
                Modifier.align(Alignment.CenterStart).then(if(embedded)Modifier else Modifier.tourTarget(TourTarget.PLAYER_MINIMIZE))) {
                if(lyricsMode) lyricsMode=false else minimize()
            }
            Row(Modifier.align(Alignment.CenterEnd),verticalAlignment=Alignment.CenterVertically) {
                MusicVideoButton(m.musicVideo.phase,m.videoModeSelected,if(embedded)40 else 48) {
                    if(embedded && !m.videoModeSelected)m.showPlayer()
                    m.toggleMusicVideo(displayedLyrics=lyricsMode || immersive)
                }
                val castContext = LocalContext.current
                val castController = remember(castContext) { `in`.nishantapps.vesper.playback.CastOutputController(castContext.applicationContext) }
                DisposableEffect(castController) {
                    castController.start()
                    onDispose { castController.stop() }
                }
                val activeCast by castController.activeRoute.collectAsState()
                PlayerAction(
                    if (activeCast != null) RecordIcons.CastConnected else RecordIcons.Cast,
                    if (activeCast != null) "Casting to ${activeCast!!.name}" else "Cast",
                    selected = activeCast != null,
                    size = if (embedded) 40 else 48
                ) { more("Cast") }
                if(embedded)PlayerAction(RecordIcons.Album,stringResource(R.string.ui_open_full_player),size=40,onClick=m::showPlayer)
                PlayerAction(RecordIcons.More,stringResource(R.string.ui_song_options),size=if(embedded)40 else 48) { m.openSongMenu(record,track) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if(immersive) {
            if(showVideo) {
                MusicVideoSurface(m.musicVideo,m.playing,active,18.dp,Modifier.heightIn(max=if(short)150.dp else 320.dp)
                    .aspectRatio(m.musicVideo.aspectRatio))
                Spacer(Modifier.height(8.dp))
            }
            PlayerLyrics(m,Modifier.weight(1f).fillMaxWidth(),visible=wantsLyrics,focused=!lyricsMode,immersive=true,
                onExpand={lyricsMode=true})
            Spacer(Modifier.height(8.dp))
        } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            val metadataHeight=90.dp.coerceAtMost(maxHeight*.34f)
            val largeSize=minOf(420.dp,maxWidth,(maxHeight-metadataHeight-18.dp).coerceAtLeast(1.dp))
            val smallSize=minOf(72.dp,maxWidth*.26f,(maxHeight*.32f).coerceAtLeast(1.dp))
            val smallRow=maxOf(smallSize,66.dp).coerceAtMost(maxHeight)
            fun between(a:Dp,b:Dp)=a+(b-a)*progress
            val artworkWidth=between(largeSize,smallSize)
            val artworkHeight=artworkWidth
            val largeY=((maxHeight-metadataHeight-largeSize)/2).coerceAtLeast(0.dp)
            val discX=between((maxWidth-largeSize)/2,0.dp)
            val discY=between(largeY,(smallRow-smallSize)/2)
            val infoX=between(0.dp,smallSize+12.dp)
            val infoY=between((maxHeight-metadataHeight).coerceAtLeast(0.dp),0.dp)
            val infoHeight=between(metadataHeight,smallRow)
            val infoWidth=(maxWidth-infoX).coerceAtLeast(1.dp)
            // Reveal just the lyric viewport from below. No full-screen crossfade or scroll.
            transition.AnimatedVisibility(visible={it},modifier=Modifier.fillMaxSize().padding(top=smallRow+8.dp),
                enter=slideInVertically(tween(460,easing=FastOutSlowInEasing)){it}+fadeIn(tween(300,delayMillis=90)),
                exit=slideOutVertically(tween(380,easing=FastOutSlowInEasing)){it}+fadeOut(tween(220))) {
                PlayerLyrics(m,Modifier.fillMaxSize(),visible=lyricsMode)
            }
            // Keep this node mounted (and its rotation state intact) throughout the transition.
            Box(Modifier.offset(x=discX,y=discY).size(artworkWidth,artworkHeight)
                .playerGestureSurface(track.id,gestures,swipeDirections,onGesture,doubleTap=true,
                    ringSeek=if(vinyl && !showVideo && m.duration>0)commitRing else null,onDragMotion=reportMotion,
                    onRingPreview=previewRing,onRingCancel=cancelRing),
                contentAlignment=Alignment.Center) {
                TrackArtworkExchange(track.id,r,direction,vinyl,Modifier.fillMaxSize().graphicsLayer { alpha=artworkAlpha }.then(artHandoff).then(if(vinyl)Modifier else Modifier.clipToBounds()),motionX) { item ->
                if(vinyl) {
                    VinylSeekFace(item,m.playing && !showVideo && item.id==r.id,ringDraft ?: smoothState.value,ringDraft!=null,
                        ringRotation,onSeek={ value -> previewRing(value);commitRing(value) },enabled=m.duration>0 && !showVideo,artworkDecodeSize=largeSize*.40f)
                } else {
                    val corner=between(22.dp,12.dp)
                    val shape=RoundedCornerShape(corner)
                    Box(Modifier.fillMaxSize().shadow(8.dp*(1f-progress),shape,clip=false).clip(shape)) {
                        Cover(item,Modifier.fillMaxSize(),description=stringResource(R.string.ui_album_artwork),decodeSize=largeSize)
                    }
                }
                }
                if(showVideo) MusicVideoSurface(m.musicVideo,m.playing,active,between(18.dp,8.dp),
                    Modifier.graphicsLayer { translationX=motionX.value }.aspectRatio(m.musicVideo.aspectRatio))
            }
            // Fade metadata briefly while its path crosses the moving disc.
            val infoAlpha=(abs(progress-.5f)*3.3f-.35f).coerceIn(0f,1f)
            Row(Modifier.offset(x=infoX,y=infoY).width(infoWidth).height(infoHeight)
                .graphicsLayer { alpha=infoAlpha },
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).playerGestureSurface(track.id,gestures,swipeDirections,onGesture,onDragMotion=reportMotion).padding(end=8.dp).then(metadataHandoff)) {
                    TrackTextExchange(track.id,track.title,r.artist,direction) { frameId,title,artist ->
                        Column {
                            Text(title,color=Ink,fontSize=((if(embedded)23f else 26f)-(if(embedded)6f else 9f)*progress).sp,
                                lineHeight=((if(embedded)27f else 30f)-(if(embedded)7f else 10f)*progress).sp,fontWeight=FontWeight.SemiBold,
                                letterSpacing=(-.8f*(1f-progress)).sp,maxLines=if(progress<.1f && metadataHeight>=88.dp)2 else 1,overflow=TextOverflow.Ellipsis)
                            Spacer(Modifier.height(3.dp*(1f-progress)))
                            PlaybackArtistRow(artist,(15f-2f*progress).sp,audio?.takeIf { it.trackId==frameId },openQuality)
                        }
                    }
                }
                val song=SongMenuTarget(record,track).song
                PlayerAction(if(song.id in m.liked)RecordIcons.HeartFilled else RecordIcons.Heart,
                    if(song.id in m.liked)stringResource(R.string.ui_remove_saved_song) else stringResource(R.string.ui_save_song),selected=song.id in m.liked){m.toggleLike(song)}
            }
        }
        Column(Modifier.fillMaxWidth().then(if(immersive && !embedded)
            Modifier.immersiveFooterSmoke(Accent,horizontal)
            else Modifier)) {
        if(immersive) {
                Row(Modifier.fillMaxWidth().height(76.dp)
                    .padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(60.dp).playerGestureSurface(track.id,gestures,swipeDirections,onGesture,
                        doubleTap=true,onDragMotion=reportMotion)) {
                        TrackArtworkExchange(track.id,r,direction,false,Modifier.fillMaxSize().then(artHandoff),motionX) { item ->
                            Cover(item,Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)),description=stringResource(R.string.ui_album_artwork))
                        }
                    }
                    Column(Modifier.weight(1f).playerGestureSurface(track.id,gestures,swipeDirections,onGesture,onDragMotion=reportMotion).padding(horizontal=12.dp).then(metadataHandoff),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        TrackTextExchange(track.id,track.title,track.artist ?: r.artist,direction) { frameId,title,artist ->
                            Column {
                                Text(title,color=Ink,fontSize=21.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                                PlaybackArtistRow(artist,14.sp,audio?.takeIf { it.trackId==frameId },openQuality)
                            }
                        }
                    }
                    val song=SongMenuTarget(record,track).song
                    PlayerAction(if(song.id in m.liked)RecordIcons.HeartFilled else RecordIcons.Heart,
                        if(song.id in m.liked)stringResource(R.string.ui_remove_saved_song) else stringResource(R.string.ui_save_song),selected=song.id in m.liked){m.toggleLike(song)}
                }
        }
        Spacer(Modifier.height(sectionGap))
        // Keep the original circular seek wheel for Vinyl; other layouts use a linear seek bar.
        if(!vinyl) {
            SmoothPlayerSeek(track.id,m,smoothState,seek,compact=true)
        } else Row(Modifier.fillMaxWidth().height(22.dp).padding(horizontal=4.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            Text(time(ringDraft?.let{(it*m.duration).toLong()} ?: m.position),fontSize=11.sp,color=Muted)
            Text(time(m.duration),fontSize=11.sp,color=Muted)
        }
        if(m.remotePlaybackError!=null) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(m.remotePlaybackError.orEmpty(),Modifier.weight(1f),fontSize=11.sp,color=Accent,maxLines=1,overflow=TextOverflow.Ellipsis)
                GlassActionButton(onClick=m::retryNativePlayback) { Text(stringResource(R.string.ui_retry)) }
            }
        }
        Spacer(Modifier.height(sectionGap))
        BoxWithConstraints(Modifier.fillMaxWidth().height(if(embedded)64.dp else 72.dp)) {
            val compactControls=maxWidth<300.dp
            val sideSize=if(embedded && compactControls)40 else if(compactControls)44 else 48
            val playSize=if(embedded)58 else if(compactControls)62 else 70
            val minimumWidth=(4*sideSize+playSize).dp
            Row(Modifier.fillMaxWidth().then(if(maxWidth<minimumWidth)Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                .widthIn(min=minimumWidth),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                ShuffleControl(m,sideSize)
                PlayerAction(RecordIcons.Previous,stringResource(R.string.ui_previous),size=sideSize,glyph=28,onClick={changeSong(false,false)})
                GlassIcon(if(m.playing||m.buffering)RecordIcons.Pause else RecordIcons.Play,
                    uiText(if(m.playing||m.buffering)stringResource(R.string.ui_pause) else stringResource(R.string.ui_play)),size=playSize,glyphSize=34,
                    selected=true,themed=true,animateGlyph=true,onClick=m::toggle)
                PlayerAction(RecordIcons.Next,stringResource(R.string.ui_next),size=sideSize,glyph=28,onClick={changeSong(true)})
                PlayerAction(if(m.repeatOne)RecordIcons.RepeatOne else RecordIcons.Repeat,
                    if(m.repeatOne)stringResource(R.string.ui_repeat_one) else if(m.repeat)stringResource(R.string.ui_repeat_all) else stringResource(R.string.ui_repeat_off),
                    selected=m.repeat,size=sideSize,onClick=m::toggleRepeat)
            }
        }
        Spacer(Modifier.height(sectionGap))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(!immersive) {
                PlayerViewTab(RecordIcons.Album,stringResource(R.string.ui_player),!lyricsMode,Modifier.weight(1f)){lyricsMode=false}
            }
            PlayerViewTab(RecordIcons.Lyrics,stringResource(R.string.ui_lyrics),immersive || lyricsMode,Modifier.weight(1f).then(if(embedded)Modifier else Modifier.tourTarget(TourTarget.PLAYER_LYRICS))){lyricsMode=!lyricsMode}
            PlayerViewTab(RecordIcons.Queue,stringResource(R.string.ui_queue),false,Modifier.weight(1f).then(if(embedded)Modifier else Modifier.tourTarget(TourTarget.PLAYER_QUEUE))){
                m.loadRemotePlaybackContext();more("Queue")
            }
        }
        Spacer(Modifier.height(bottomGap))
        }
    }
    }
    if(mountVideo) {
        val layer=if(revealVideo || reveal>.001f)1f else -1f
        Box(Modifier.matchParentSize().zIndex(layer).graphicsLayer {
            // Uniform scaling preserves video aspect; the rounded artwork-like reveal
            // expands into the edge-to-edge video stage without a black intermediate screen.
            alpha=reveal.coerceAtLeast(.001f)
            val scale=.88f+.12f*reveal
            scaleX=scale;scaleY=scale
            transformOrigin=TransformOrigin(.5f,.38f)
            shape=RoundedCornerShape((24f*(1f-reveal)).dp)
            clip=reveal<.999f
        }) {
            MusicVideoPlayer(m,track.id,track.title,track.artist ?: r.artist,artwork=r,initialLyrics=true,
                active=active,interactive=active && revealVideo,modalOpen=qualitySheetOpen,more=more,
                onOptions={m.openSongMenu(record,track)},onMinimize=onMinimize)
        }
    }
    }
}


@Composable
private fun ShuffleControl(m:RoomModel,size:Int) {
    var expanded by remember{mutableStateOf(false)}
    val mode=m.shuffleChoice
    val selected=mode!=ShuffleChoice.OFF
    Box {
        PlayerAction(RecordIcons.Shuffle,mode.label,size=size,selected=selected,onClick={expanded=true})
        if(m.smartShuffle)Text(stringResource(R.string.ui_s),color=Accent,fontSize=9.sp,fontWeight=FontWeight.Bold,
            modifier=Modifier.align(Alignment.TopEnd).padding(2.dp))
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
            ShuffleChoice.entries.forEach { choice ->
                DropdownMenuItem(text={
                    Column {
                        Text(uiText(choice.label),fontWeight=if(choice==mode)FontWeight.SemiBold else FontWeight.Normal)
                        if(choice==ShuffleChoice.SMART)Text(stringResource(R.string.ui_variety_favorites_and_recent_listens),fontSize=11.sp,color=Muted)
                        if(choice==ShuffleChoice.OFF && m.smartShuffle)Text(stringResource(R.string.ui_keep_the_current_queue_order),fontSize=11.sp,color=Muted)
                    }
                },enabled=!m.smartShuffleBusy,onClick={expanded=false;m.setShuffleChoice(choice)},
                    trailingIcon={if(choice==mode)Icon(RecordIcons.Done,stringResource(R.string.ui_selected),tint=Accent)})
            }
            if(m.smartShuffleBusy)DropdownMenuItem(text={Text(stringResource(R.string.ui_arranging_upcoming_songs))},enabled=false,onClick={})
        }
    }
}
