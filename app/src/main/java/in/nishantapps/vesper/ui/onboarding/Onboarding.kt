package `in`.nishantapps.vesper.ui.onboarding

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.content.Context
import android.os.Build
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

internal enum class TourGroup { HOME, MINI, PLAYER }
internal enum class TourTarget {
    SEARCH, LIBRARY, SETTINGS, MINI, PLAYER_MINIMIZE, PLAYER_LYRICS, PLAYER_QUEUE
}
internal data class TourStep(val target:TourTarget,val titleRes:Int,val detailRes:Int) {
    val title:String get()=appText(titleRes)
    val detail:String get()=appText(detailRes)
}
internal fun tourSteps(group:TourGroup):List<TourStep> = when(group) {
    TourGroup.HOME->listOf(
        TourStep(TourTarget.SEARCH,R.string.ui_find_your_music,R.string.ui_search_for_songs_albums_artists_and_playlists),
        TourStep(TourTarget.LIBRARY,R.string.ui_your_music_library,R.string.ui_find_your_saved_songs_playlists_listening_history_and_music_on),
        TourStep(TourTarget.SETTINGS,R.string.ui_make_vesper_yours,R.string.ui_choose_your_background_player_layout_lyrics_style_and_playback)
    )
    TourGroup.MINI->listOf(
        TourStep(TourTarget.MINI,R.string.ui_music_at_your_fingertips,R.string.ui_tap_or_swipe_up_to_open_the_player_swipe_left_or_right_to_chan)
    )
    TourGroup.PLAYER->listOf(
        TourStep(TourTarget.PLAYER_MINIMIZE,R.string.ui_a_player_that_moves_with_you,R.string.ui_swipe_down_to_return_to_the_mini_player_swipe_left_or_right_on),
        TourStep(TourTarget.PLAYER_LYRICS,R.string.ui_follow_the_lyrics,R.string.ui_open_lyrics_and_follow_along_when_synchronized_lyrics_are_avai),
        TourStep(TourTarget.PLAYER_QUEUE,R.string.ui_what_s_playing_next,R.string.ui_open_the_queue_to_see_upcoming_songs_add_music_or_change_their)
    )
}

internal data class TourProgress(val completed:Set<TourGroup> = emptySet(),val skipped:Boolean=false) {
    fun canShow(group:TourGroup)=!skipped && group !in completed
    fun finish(group:TourGroup)=copy(completed=completed+group)
    fun skip()=TourProgress(skipped=true)
    fun encode()=if(skipped)"SKIPPED" else completed.sortedBy{it.ordinal}.joinToString(","){it.name}
    companion object {
        fun decode(raw:String?)=if(raw=="SKIPPED")TourProgress(skipped=true)
        else TourProgress(raw.orEmpty().split(',').mapNotNull { name->TourGroup.entries.firstOrNull{it.name==name} }.toSet())
    }
}
internal class TourController(context:Context) {
    private val prefs=context.getSharedPreferences("vesper_onboarding",Context.MODE_PRIVATE)
    var progress by mutableStateOf(TourProgress.decode(prefs.getString("v1",null)));private set
    var group by mutableStateOf<TourGroup?>(null);private set
    var index by mutableIntStateOf(0);private set
    val step get()=group?.let{tourSteps(it).getOrNull(index)}
    fun start(group:TourGroup) { if(this.group==null && progress.canShow(group)){index=0;this.group=group} }
    fun next() {
        val current=group ?: return
        if(index+1>=tourSteps(current).size) {
            progress=progress.finish(current);group=null;index=0;save()
        } else index++
    }
    fun skip() { progress=progress.skip();group=null;index=0;save() }
    fun suspendTour(){group=null;index=0}
    fun replay(){progress=TourProgress();group=null;index=0;save()}
    private fun save(){prefs.edit().putString("v1",progress.encode()).apply()}
}
internal class TourRegistry {
    val bounds=mutableStateMapOf<TourTarget,Rect>()
}
internal val LocalTourRegistry=compositionLocalOf<TourRegistry?>{null}
@Composable
internal fun Modifier.tourTarget(target:TourTarget):Modifier {
    val registry=LocalTourRegistry.current ?: return this
    DisposableEffect(registry,target){onDispose{registry.bounds.remove(target)}}
    return onGloballyPositioned { coords ->
        if(coords.isAttached)registry.bounds[target]=coords.boundsInRoot()
    }
}

/** Choose above or below the spotlight, clamped to the safe screen area. */
internal fun tourCardY(target:Rect,top:Float,bottom:Float,cardHeight:Float,gap:Float):Float {
    val below=bottom-target.bottom-gap
    val above=target.top-top-gap
    val preferred=if(below>=cardHeight || below>=above)target.bottom+gap else target.top-gap-cardHeight
    return preferred.coerceIn(top,(bottom-cardHeight).coerceAtLeast(top))
}

@Composable
internal fun Modifier.tourBackdrop(target:Rect?):Modifier {
    if(target==null)return this
    val sharp=rememberGraphicsLayer()
    val blurred=rememberGraphicsLayer()
    val density=LocalDensity.current
    val radius=with(density){10.dp.toPx()}
    val supported=Build.VERSION.SDK_INT>=31
    SideEffect { blurred.renderEffect=if(supported)BlurEffect(radius,radius,TileMode.Clamp) else null }
    return drawWithContent {
        val rect=target.inflate(5.dp.toPx())
        val hole=Path().apply{addRoundRect(RoundRect(rect,CornerRadius(18.dp.toPx())))}
        if(supported) {
            sharp.record { this@drawWithContent.drawContent() }
            blurred.record { drawLayer(sharp) }
            drawLayer(blurred)
            clipPath(hole){drawLayer(sharp)}
        } else drawContent()
        clipPath(hole,clipOp=ClipOp.Difference) {
            drawRect(Color.Black.copy(alpha=if(supported).52f else .75f))
        }
        drawRoundRect(Color.White.copy(alpha=.80f),rect.topLeft,rect.size,
            CornerRadius(18.dp.toPx()),style=Stroke(1.4.dp.toPx()))
    }
}

@Composable
internal fun TourOverlay(controller:TourController,target:Rect) {
    val group=controller.group ?: return
    val step=controller.step ?: return
    val total=tourSteps(group).size
    val safe=WindowInsets.safeDrawing.asPaddingValues()
    val density=LocalDensity.current
    val top=with(density){(safe.calculateTopPadding()+12.dp).toPx()}
    val bottomInset=with(density){(safe.calculateBottomPadding()+12.dp).toPx()}
    val gap=with(density){18.dp.toPx()}
    Box(Modifier.fillMaxSize()
        // This sibling catches all touches outside the card, including the spotlight.
        .pointerInput(Unit){awaitPointerEventScope {
            while(true){val event=awaitPointerEvent(PointerEventPass.Final);event.changes.forEach{it.consume()}}
        }}) {
        Layout(content={
            Column(Modifier.widthIn(max=340.dp).background(Color(0xff25212c),RoundedCornerShape(24.dp))
                .glass(24,1.25f).padding(18.dp)
                .semantics{paneTitle=appText(R.string.ui_vesper_introduction);liveRegion=LiveRegionMode.Polite},
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(if(group==TourGroup.HOME)stringResource(R.string.ui_welcome_to_vesper_value_value , (controller.index+1).toString(), (total).toString())
                    else if(group==TourGroup.MINI)stringResource(R.string.ui_mini_player_tip) else stringResource(R.string.ui_player_tips_value_value , (controller.index+1).toString(), (total).toString()),
                    color=Accent,fontSize=12.sp,fontWeight=FontWeight.Medium)
                key(step.target) {
                    Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(step.title,color=Ink,fontSize=21.sp,fontWeight=FontWeight.SemiBold)
                        Text(step.detail,color=Ink.copy(alpha=.84f),fontSize=14.sp,lineHeight=20.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    GlassActionButton(controller::skip,Modifier.weight(1f)){Text(stringResource(R.string.ui_skip_tour))}
                    GlassActionButton(controller::next,Modifier.weight(1f)){
                        Text(if(controller.index==total-1)stringResource(R.string.ui_done) else stringResource(R.string.ui_next),color=Accent)
                    }
                }
            }
        },modifier=Modifier.fillMaxSize()) { measurables,constraints ->
            val w=constraints.maxWidth
            val h=constraints.maxHeight
            val available=(h-top-bottomInset).roundToInt().coerceAtLeast(1)
            val horizontal=16.dp.roundToPx()
            val card=measurables.single().measure(Constraints(maxWidth=(w-horizontal*2).coerceAtLeast(1),maxHeight=available))
            val y=tourCardY(target,top,h-bottomInset,card.height.toFloat(),gap)
            layout(w,h){card.place((w-card.width)/2,y.roundToInt())}
        }
    }
}
