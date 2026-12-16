package `in`.nishantapps.vesper.ui.adaptive

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.clipToBounds
import `in`.nishantapps.vesper.ui.theme.AppBackground
import `in`.nishantapps.vesper.ui.theme.PreparedFluid
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import `in`.nishantapps.vesper.ui.player.PlayerScreen
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import kotlinx.coroutines.launch

/** Shared sheet owner; no second set of playback/settings state in the panel. */
internal class SidePlayerHost {
    var openSheet:((String)->Unit)?=null
    var modalOpen by mutableStateOf(false)
}

/**
 * Every viewport uses the original full-featured application. The optional
 * second pane is additive; it never substitutes a different catalog or settings
 * route. Movable content keeps the existing sheet and navigation state when
 * folding, resizing or rotating between one and two panes.
 */
@Composable
internal fun AdaptiveRoom(m: RoomModel, themeRecord:Record?,prepared:PreparedFluid?,sideHost:SidePlayerHost,standardContent: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val mode = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val watch = mode == Configuration.UI_MODE_TYPE_WATCH ||
        remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH) }
    val tv = mode == Configuration.UI_MODE_TYPE_TELEVISION ||
        remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val hasTrack=m.currentRecord?.let{!it.isDemo && it.tracks.getOrNull(m.trackIndex)!=null}==true
    var sideHidden by rememberSaveable{mutableStateOf(false)}
    LaunchedEffect(hasTrack){if(!hasTrack)sideHidden=false}
    // Never allocate an empty player pane or duplicate the dedicated player.
    val showSide=hasTrack && !sideHidden && m.screen in listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY,Screen.BROWSE)
    val latestContent by rememberUpdatedState(standardContent)
    val fullRoom = remember { movableContentOf { latestContent() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Night)) {
        val outerWidth=maxWidth
        val outerHeight=maxHeight
        val viewport=vesperViewport(outerWidth.value,outerHeight.value,watch,tv)
        val pane=fullRoomPane(outerWidth.value,outerHeight.value,watch,tv,configuration.isScreenRound,showPlayerPane=showSide)
        // Keep one continuous artwork-reactive background behind both surfaces,
        // including custom gradients and solid/monochrome modes. The phone
        // retains its existing refraction capture and background renderer.
        if(pane.sharedBackdrop)AppBackground(themeRecord,m.playing,m.youtubeAccountRevision,prepared,
            m.backgroundPreferences,motionEnabled=m.motionBackground,modifier=Modifier.fillMaxSize())
        CompositionLocalProvider(LocalAdaptiveLayout provides pane) {
            if(pane.sharedBackdrop) {
                val inset=if(tv)adaptiveHorizontalInset(outerWidth.value,false,true).dp else 0.dp
                val panelWidth=sidePlayerWidth((outerWidth-inset*2).value).dp
                val reserved by animateDpAsState(if(pane.twoPane)panelWidth+12.dp else 0.dp,
                    tween(380,easing=FastOutSlowInEasing),label="side player width")
                Row(Modifier.fillMaxSize().padding(horizontal=inset,vertical=if(tv)12.dp else 0.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) { fullRoom() }
                    if(reserved>0.dp)Box(Modifier.width(reserved).fillMaxHeight().clipToBounds()) {
                        Box(Modifier.wrapContentWidth(Alignment.Start,unbounded=true)
                            .width(panelWidth+12.dp).fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical+WindowInsetsSides.End))
                            // Equal outer clearance, including below the rounded bottom.
                            .padding(16.dp)) {
                            val shape=RoundedCornerShape(30.dp)
                            // One translucent surface, without a stroked rim or
                            // elevation layer that can show through on older GPUs.
                            Box(Modifier.fillMaxSize()
                                .clip(shape)
                                .background(Brush.verticalGradient(
                                    0f to Night.copy(alpha=.20f),
                                    .46f to Night.copy(alpha=.24f),
                                    1f to Night.copy(alpha=.48f)))) {
                                if(hasTrack) {
                                    Box(Modifier.fillMaxSize().then(if(sideHost.modalOpen || !pane.twoPane)
                                        Modifier.clearAndSetSemantics{} else Modifier)) {
                                        PlayerScreen(m,more={sideHost.openSheet?.invoke(it)},
                                            embedded=true,active=pane.twoPane,qualitySheetOpen=sideHost.modalOpen || !pane.twoPane,
                                            onMinimize={sideHidden=true})
                                    }
                                }
                                if(sideHost.modalOpen || !pane.twoPane)Box(Modifier.matchParentSize()
                                    .background(Color.Black.copy(alpha=.20f))
                                    .clearAndSetSemantics{}
                                    .pointerInput(Unit){
                                        awaitPointerEventScope {
                                            while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}
                                        }
                                    })
                            }
                        }
                    }
                }
            } else if(viewport==VesperViewport.WATCH || pane.verySmall) {
                // The complete application remains available on unusually tiny
                // viewports. A bounded scrollable surface is a compatibility
                // fallback, not a native Wear layout; no actions are removed.
                val scroll=rememberScrollState()
                val coroutine=rememberCoroutineScope()
                val rotary=remember { FocusRequester() }
                val edge=if(configuration.isScreenRound)8.dp else 0.dp
                val density=LocalDensity.current
                val scale=compatibilityDensityScale((outerWidth-edge*2).value)
                val adaptedDensity=Density(density.density*scale,density.fontScale)
                val input=if(watch)Modifier.onRotaryScrollEvent {
                    coroutine.launch { scroll.scrollBy(it.verticalScrollPixels) };true
                }.focusRequester(rotary).focusable() else Modifier
                LaunchedEffect(watch) { if(watch)rotary.requestFocus() }
                Box(Modifier.fillMaxSize().padding(horizontal=edge).then(input).verticalScroll(scroll)) {
                    CompositionLocalProvider(LocalDensity provides adaptedDensity) {
                        Box(Modifier.fillMaxWidth().height(maxOf(440.dp,outerHeight/scale))) { fullRoom() }
                    }
                }
            } else {
                fullRoom()
            }
        }
    }
}
