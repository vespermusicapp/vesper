package `in`.nishantapps.vesper.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.localization.uiText
import kotlinx.coroutines.delay

/** A single full-canvas video, with independently fading lyrics and floating transport chrome. */
@Composable
internal fun MusicVideoPlayer(
    m:RoomModel,trackId:String,title:String,artist:String,artwork:Record,initialLyrics:Boolean,
    active:Boolean,modalOpen:Boolean,more:(String)->Unit,onOptions:()->Unit,onMinimize:()->Unit
) {
    var paneOpen by rememberSaveable(trackId){mutableStateOf(initialLyrics)}
    var controls by rememberSaveable(trackId){mutableStateOf(true)}
    var zoom by rememberSaveable(trackId){mutableFloatStateOf(1f)}
    var panX by rememberSaveable(trackId){mutableFloatStateOf(0f)}
    var panY by rememberSaveable(trackId){mutableFloatStateOf(0f)}
    var zoomNotice by remember { mutableLongStateOf(0L) }
    var zooming by remember { mutableStateOf(false) }
    var noticeVisible by remember { mutableStateOf(false) }
    fun updateFraming(value:VideoFraming) {
        zoom=value.zoom;panX=value.panX;panY=value.panY
        zoomNotice=android.os.SystemClock.elapsedRealtime()
        noticeVisible=true
    }
    LaunchedEffect(zoomNotice,zooming) {
        if(!zooming && noticeVisible) {delay(900L);noticeVisible=false}
    }
    var interacting by remember { mutableStateOf(false) }
    var lastInteraction by remember { mutableLongStateOf(0L) }
    val touch:()->Unit={lastInteraction=android.os.SystemClock.elapsedRealtime()}
    fun toggleLyrics() {
        paneOpen=!paneOpen
        touch()
    }
    LaunchedEffect(controls,m.playing,m.buffering,interacting,lastInteraction,modalOpen,active) {
        if(controls && m.playing && !m.buffering && !interacting && !modalOpen && active) {
            delay(3500)
            controls=false
        }
    }
    BackHandler(active && !modalOpen) {
        if(paneOpen) {paneOpen=false;controls=true;touch()}
        else m.closeMusicVideo()
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
        // Observe touch without stealing scrolling or seek gestures from the overlay.
        awaitPointerEventScope {
            while(true) {
                val event=awaitPointerEvent(PointerEventPass.Initial)
                val pressed=event.changes.any{it.pressed}
                if(pressed!=interacting){interacting=pressed;touch()}
            }
        }
    }) {
        val sideways=maxWidth>=560.dp && maxWidth>maxHeight*1.10f
        val panelWidth=(maxWidth*.45f).coerceIn(248.dp,480.dp)
        val panelHeight=(maxHeight*.49f).coerceAtLeast(120.dp).coerceAtMost(maxHeight*.62f)
        val density=LocalDensity.current
        val viewport=with(density){videoViewport(m.musicVideo.aspectRatio,maxWidth.toPx(),maxHeight.toPx())}
        val frame=viewport.clamp(VideoFraming(zoom,panX,panY))
        MusicVideoStage(m,trackId,active,controls,paneOpen,frame,
            onFraming={updateFraming(it);touch()},onZooming={zooming=it;touch()},
            onToggleControls={controls=!controls;touch()},
            onSwipeLyrics={open->paneOpen=open;touch()})
        if(sideways) {
            AnimatedVisibility(paneOpen,Modifier.align(Alignment.CenterEnd),
                enter=slideInHorizontally(tween(360,easing=FastOutSlowInEasing)){it/4}+fadeIn(tween(300)),
                exit=slideOutHorizontally(tween(320,easing=FastOutSlowInEasing)){it/4}+fadeOut(tween(260))) {
                VideoLyricsPanel(m,Modifier.width(panelWidth).fillMaxHeight(),true,active,controls,
                    onClose={paneOpen=false;touch()})
            }
        } else {
            AnimatedVisibility(paneOpen,Modifier.align(Alignment.BottomCenter),
                enter=slideInVertically(tween(360,easing=FastOutSlowInEasing)){it/4}+fadeIn(tween(300)),
                exit=slideOutVertically(tween(320,easing=FastOutSlowInEasing)){it/4}+fadeOut(tween(260))) {
                VideoLyricsPanel(m,Modifier.fillMaxWidth().height(panelHeight),false,active,controls,
                    onClose={paneOpen=false;touch()})
            }
        }
        // Transport is drawn last, so the progress bar spans the entire screen,
        // and opening the lyric overlay can never cover the exit or fit controls.
        val transportEnd by animateDpAsState(if(sideways && paneOpen)panelWidth*.55f else 0.dp,
            tween(340,easing=FastOutSlowInEasing),label="video transport inset")
        val transportBottom by animateDpAsState(if(!sideways && paneOpen)panelHeight else 0.dp,
            tween(340,easing=FastOutSlowInEasing),label="video transport bottom")
        VideoChrome(m,trackId,title,artist,artwork,controls,paneOpen,frame.zoom>1.02f,transportEnd,transportBottom,
            onToggleLyrics={toggleLyrics()},onToggleFit={updateFraming(viewport.fitOrFill(frame));touch()},
            onOptions={controls=true;touch();onOptions()},
            onQueue={controls=true;touch();m.loadRemotePlaybackContext();more("Queue")},
            onMinimize=onMinimize)
        AnimatedVisibility(noticeVisible,Modifier.align(Alignment.TopCenter).windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top=if(controls)64.dp else 16.dp),
            enter=fadeIn(tween(140))+scaleIn(initialScale=.94f),exit=fadeOut(tween(230))) {
            Text(viewport.label(frame),color=Ink,fontSize=14.sp,fontWeight=FontWeight.SemiBold,
                modifier=Modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha=.62f))
                    .padding(horizontal=18.dp,vertical=8.dp))
        }
    }
}

@Composable
private fun VideoLyricsPanel(
    m:RoomModel,modifier:Modifier,sideways:Boolean,active:Boolean,controls:Boolean,onClose:()->Unit
) {
    val accent=Accent
    // No opaque card or sharp boundary: a long feathered smoke ramp keeps the
    // moving video visible underneath every part of the lyric pane.
    val smoke=if(sideways)Brush.horizontalGradient(
        0f to Color.Transparent,.09f to Color.Transparent,.22f to Night.copy(alpha=.52f),
        .55f to Night.copy(alpha=.71f),1f to Color.Black.copy(alpha=.81f))
    else Brush.verticalGradient(
        0f to Color.Transparent,.12f to Color.Transparent,.26f to Night.copy(alpha=.52f),
        .57f to Night.copy(alpha=.71f),1f to Color.Black.copy(alpha=.81f))
    val haze=if(sideways)Brush.horizontalGradient(
        0f to Color.Transparent,.44f to Color.Transparent,1f to accent.copy(alpha=.075f))
    else Brush.verticalGradient(0f to Color.Transparent,.44f to Color.Transparent,1f to accent.copy(alpha=.075f))
    BoxWithConstraints(modifier.clipToBounds().background(smoke).background(haze)) {
        val lead=if(sideways)(maxWidth*.19f).coerceIn(34.dp,80.dp) else 20.dp
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
            if(sideways)WindowInsetsSides.End+WindowInsetsSides.Vertical else WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))
            .padding(start=lead,end=20.dp,top=if(sideways)32.dp else 23.dp,bottom=44.dp)) {
            PlayerLyrics(m,Modifier.fillMaxSize(),visible=active,compactVideo=true,centeredVideoOverlay=true)
        }
        // When chrome fades away only a discreet, actionable glass handle remains.
        AnimatedVisibility(!controls,Modifier.align(Alignment.TopCenter).then(if(sideways)Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) else Modifier),
            enter=fadeIn(tween(220)),exit=fadeOut(tween(180))) {
            val label=uiText("Close lyrics")
            Box(Modifier.widthIn(min=124.dp).height(34.dp)
                .semantics{contentDescription=label}
                .clickable(role=Role.Button,onClick=onClose),contentAlignment=Alignment.Center) {
                Box(Modifier.width(88.dp).height(3.dp).clip(RoundedCornerShape(3.dp))
                    .background(Ink.copy(alpha=.48f)))
            }
        }
    }
}

@Composable
private fun MusicVideoStage(
    m:RoomModel,trackId:String,active:Boolean,controls:Boolean,paneOpen:Boolean,frame:VideoFraming,
    onFraming:(VideoFraming)->Unit,onZooming:(Boolean)->Unit,onToggleControls:()->Unit,onSwipeLyrics:(Boolean)->Unit
) {
    val changeControls by rememberUpdatedState(onToggleControls)
    val changePane by rememberUpdatedState(onSwipeLyrics)
    val changeFraming by rememberUpdatedState(onFraming)
    val changeZooming by rememberUpdatedState(onZooming)
    val currentFrame by rememberUpdatedState(frame)
    val currentAspect by rememberUpdatedState(m.musicVideo.aspectRatio)
    var ambient by remember(trackId) { mutableStateOf<VideoAmbientColors?>(null) }
    val scrim by animateFloatAsState(if(controls).20f else if(paneOpen).045f else 0f,
        tween(280),label="video chrome smoke")
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(Color.Black)) {
        val aspect=m.musicVideo.aspectRatio.coerceIn(.4f,2.6f)
        val density=LocalDensity.current
        val viewport=with(density){videoViewport(aspect,maxWidth.toPx(),maxHeight.toPx())}
        val framing=viewport.clamp(frame)
        val gap=viewport.hasGap(framing)
        val width=with(density){viewport.fitWidth.toDp()}
        val height=with(density){viewport.fitHeight.toDp()}
        if(gap)VideoAmbientBackdrop(ambient,Modifier.matchParentSize())
        // The same fitted texture is retained through all zooms; only its rendered layer moves.
        // This preserves aspect ratio, audio/lyric timing and the decoded stream resolution.
        MusicVideoSurface(m.musicVideo,m.playing,active,0.dp,
            Modifier.align(Alignment.Center).size(width,height).graphicsLayer {
                scaleX=framing.zoom;scaleY=framing.zoom
                translationX=framing.panX*viewport.width;translationY=framing.panY*viewport.height
            },sampleAmbient=gap,onAmbient={ambient=it})
        if(scrim>0f)Box(Modifier.matchParentSize().background(Color.Black.copy(alpha=scrim)))
        Box(Modifier.matchParentSize()
            .pointerInput(trackId) {
                // Claim only multi-touch. One-finger tap/double-tap and lyric swipes retain priority.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                    var transforming=false
                    var latest=currentFrame
                    try {
                        do {
                            val event=awaitPointerEvent(PointerEventPass.Initial)
                            if(event.changes.count{it.pressed && it.previousPressed}>=2) {
                                if(!transforming){transforming=true;latest=currentFrame;changeZooming(true)}
                                val center=event.calculateCentroid(useCurrent=false)
                                val pan=event.calculatePan()
                                val geometry=videoViewport(currentAspect,size.width.toFloat(),size.height.toFloat())
                                latest=geometry.gesture(latest,event.calculateZoom(),center.x,center.y,pan.x,pan.y)
                                changeFraming(latest)
                            }
                            if(transforming || event.changes.count{it.pressed}>=2)
                                event.changes.forEach{it.consume()}
                        } while(event.changes.any{it.pressed})
                    } finally {if(transforming)changeZooming(false)}
                }
            }
            .pointerInput(trackId) {
                detectTapGestures(onTap={changeControls()},onDoubleTap={at->
                    val length=m.duration
                    if(length>0) {
                        val offset=if(at.x<size.width/2)-10_000L else 10_000L
                        m.seek(((m.position+offset).coerceIn(0L,length).toDouble()/length).toFloat())
                    }
                })
            }
            .pointerInput(trackId) {
                var distance=0f
                detectHorizontalDragGestures(onDragStart={distance=0f},
                    onHorizontalDrag={change,amount->change.consume();distance+=amount},
                    onDragEnd={if(distance < -64.dp.toPx())changePane(true) else if(distance > 64.dp.toPx())changePane(false)})
            })
        if(!paneOpen) {
            val lift by animateDpAsState(if(controls)61.dp else 8.dp,tween(240),label="video caption lift")
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(bottom=lift).heightIn(max=if(maxHeight<300.dp)82.dp else 120.dp)
                .background(Brush.verticalGradient(0f to Color.Transparent,.48f to Color.Black.copy(alpha=.38f),
                    1f to Color.Black.copy(alpha=.68f)))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))
                .padding(horizontal=if(maxWidth>=420.dp)48.dp else 16.dp,vertical=2.dp)) {
                PlayerLyrics(m,Modifier.fillMaxWidth(),visible=active,videoCaption=true,compactVideo=true)
            }
        }
    }
}

/** A softly moving colour field, drawn underneath the picture rather than over its pixels. */
@Composable
private fun VideoAmbientBackdrop(colors:VideoAmbientColors?,modifier:Modifier=Modifier) {
    val fallback=Accent.copy(alpha=.22f)
    val topLeft by animateColorAsState(colors?.let{Color(it.topLeft)} ?: fallback,tween(450),label="ambient top left")
    val topRight by animateColorAsState(colors?.let{Color(it.topRight)} ?: fallback,tween(450),label="ambient top right")
    val bottomLeft by animateColorAsState(colors?.let{Color(it.bottomLeft)} ?: fallback,tween(450),label="ambient bottom left")
    val bottomRight by animateColorAsState(colors?.let{Color(it.bottomRight)} ?: fallback,tween(450),label="ambient bottom right")
    Canvas(modifier.background(Color(0xff08090d))) {
        val radius=maxOf(size.width,size.height)*.88f
        if(radius>0f) {
            listOf(topLeft to Offset(0f,0f),topRight to Offset(size.width,0f),
                bottomLeft to Offset(0f,size.height),bottomRight to Offset(size.width,size.height)).forEach { (color,center) ->
                drawRect(Brush.radialGradient(0f to color.copy(alpha=.68f),.56f to color.copy(alpha=.26f),
                    1f to Color.Transparent,center=center,radius=radius))
            }
        }
    }
}

@Composable
private fun VideoChrome(
    m:RoomModel,trackId:String,title:String,artist:String,artwork:Record,controls:Boolean,
    paneOpen:Boolean,fillVideo:Boolean,transportEnd:Dp,transportBottom:Dp,
    onToggleLyrics:()->Unit,onToggleFit:()->Unit,onOptions:()->Unit,onQueue:()->Unit,onMinimize:()->Unit
) {
    val progress=rememberSmoothProgress(trackId,m)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide=maxWidth>=620.dp
        val low=maxHeight<300.dp
        AnimatedVisibility(controls,Modifier.align(Alignment.TopCenter),
            enter=fadeIn(tween(230)),exit=fadeOut(tween(200))) {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.65f),Color.Transparent)))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top))
                .padding(horizontal=if(wide)16.dp else 7.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(wide)9.dp else 4.dp)) {
                GlassIcon(RecordIcons.Down,uiText("Minimize player"),size=if(wide)40 else 36,onClick=onMinimize)
                if(wide)Cover(artwork,Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)),
                    description="Album artwork",decodeSize=42.dp)
                Column(Modifier.weight(1f).padding(horizontal=2.dp)) {
                    Text(title,color=Ink,fontSize=if(wide)16.sp else 14.sp,fontWeight=FontWeight.SemiBold,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false))
                        m.musicVideo.videoResolution?.let { resolution ->
                            Text(resolution,color=Ink,fontWeight=FontWeight.SemiBold,fontSize=10.sp,
                                modifier=Modifier.clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha=.12f))
                                    .padding(horizontal=5.dp,vertical=2.dp),maxLines=1)
                        }
                    }
                }
                GlassIcon(if(paneOpen)RecordIcons.Close else RecordIcons.Lyrics,
                    uiText(if(paneOpen)"Close lyrics" else "Lyrics"),size=40,selected=paneOpen,onClick=onToggleLyrics)
                GlassIcon(if(fillVideo)RecordIcons.VideoFit else RecordIcons.VideoFill,
                    if(fillVideo)"Fit video" else "Fill screen",size=40,onClick=onToggleFit)
                if(wide)GlassIcon(RecordIcons.Queue,uiText("Queue"),size=40,onClick=onQueue)
                GlassIcon(RecordIcons.Video,uiText("Back to audio"),size=40,onClick=m::closeMusicVideo)
                GlassIcon(RecordIcons.More,uiText("Song options"),size=40,onClick=onOptions)
            }
        }
        AnimatedVisibility(!controls && !paneOpen,Modifier.align(Alignment.TopEnd).windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Top+WindowInsetsSides.End)).padding(12.dp),
            enter=fadeIn(),exit=fadeOut()) {
            GlassIcon(RecordIcons.Lyrics,uiText("Lyrics"),size=42,onClick=onToggleLyrics)
        }
        Box(Modifier.fillMaxSize().padding(end=transportEnd,bottom=transportBottom)) {
            AnimatedVisibility(controls,Modifier.align(Alignment.Center),enter=fadeIn(tween(200)),exit=fadeOut(tween(200))) {
                Row(horizontalArrangement=Arrangement.spacedBy(if(low)14.dp else 22.dp),verticalAlignment=Alignment.CenterVertically) {
                    GlassIcon(RecordIcons.Previous,uiText("Previous"),size=48,glyphSize=26,onClick=m::previous)
                    GlassIcon(if(m.playing||m.buffering)RecordIcons.Pause else RecordIcons.Play,
                        uiText(if(m.playing||m.buffering)"Pause" else "Play"),size=if(low)60 else 68,glyphSize=34,
                        selected=true,themed=true,foregroundOverride=Ink,animateGlyph=true,onClick=m::toggle)
                    GlassIcon(RecordIcons.Next,uiText("Next"),size=48,glyphSize=26,onClick=m::next)
                }
            }
        }
        AnimatedVisibility(controls,Modifier.align(Alignment.BottomCenter),
            enter=fadeIn(tween(230)),exit=fadeOut(tween(200))) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.65f))))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))
                .padding(horizontal=if(wide)24.dp else 14.dp,vertical=4.dp)) {
                SmoothPlayerSeek(trackId,m,progress,m::seek,compact=true)
            }
        }
    }
}
