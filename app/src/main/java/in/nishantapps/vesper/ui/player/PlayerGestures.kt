package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.*

internal enum class PlayerGesture(val labelRes:Int,val detailRes:Int) {
    NEXT(R.string.ui_swipe_left,R.string.ui_next_song_artwork_or_song_details),
    PREVIOUS(R.string.ui_swipe_right,R.string.ui_previous_song_artwork_or_song_details),
    MINIMIZE(R.string.ui_swipe_down,R.string.ui_minimize_artwork_song_details_or_header),
    LIKE(R.string.ui_double_tap_artwork,R.string.ui_like_or_unlike_the_current_song),
    EXPAND(R.string.ui_swipe_up_on_mini_player,R.string.ui_open_full_player),
    MINI_NEXT(R.string.ui_mini_player_swipe_left,R.string.ui_next_song),
    MINI_PREVIOUS(R.string.ui_mini_player_swipe_right,R.string.ui_previous_song),
    DISMISS(R.string.ui_mini_player_swipe_down,R.string.ui_stop_playback_and_dismiss)
;
    val label:String get()=appText(labelRes)
    val detail:String get()=appText(detailRes)
}

internal data class PlayerGesturePreferences(val mask:Int=255) {
    fun enabled(gesture:PlayerGesture)=mask and (1 shl gesture.ordinal)!=0
    fun with(gesture:PlayerGesture,enabled:Boolean):PlayerGesturePreferences {
        val bit=1 shl gesture.ordinal
        return copy(mask=if(enabled)mask or bit else mask and bit.inv())
    }
    companion object {
        fun decode(mask:Int)=PlayerGesturePreferences(mask and 255)
    }
}

internal fun swipeDirection(dx:Float,dy:Float,threshold:Float):PlayerGesture? {
    if(abs(dx)>=threshold && abs(dx)>abs(dy)*1.25f)
        return if(dx<0)PlayerGesture.NEXT else PlayerGesture.PREVIOUS
    if(abs(dy)>=threshold && abs(dy)>abs(dx)*1.25f)
        return if(dy>0)PlayerGesture.MINIMIZE else PlayerGesture.EXPAND
    return null
}

internal fun isVinylSeekRing(x:Float,y:Float,width:Float,height:Float):Boolean {
    val side=min(width,height)
    val distance=hypot(x-width/2,y-height/2)
    return side>0 && distance>=side*.40f && distance<=side*.56f
}

/**
 * Attach only to non-control surfaces. The seek ring owns gestures that start
 * in its outer region; the record center owns artwork gestures. A swipe locks
 * its direction after touch slop and dispatches once, on release.
 */
@Composable
internal fun Modifier.playerGestureSurface(
    identity:String,preferences:PlayerGesturePreferences,
    directions:Set<PlayerGesture>,onGesture:(PlayerGesture)->Unit,
    doubleTap:Boolean=false,ringSeek:((Float)->Unit)?=null,animate:Boolean=true,
    onDragMotion:((Offset)->Unit)?=null,
    onRingPreview:((Float)->Unit)?=null,onRingCancel:(()->Unit)?=null
):Modifier {
    val enabled=directions.filter{preferences.enabled(it)}.toSet()
    val like=doubleTap && preferences.enabled(PlayerGesture.LIKE)
    val hasRing=ringSeek!=null
    val action by rememberUpdatedState(onGesture)
    val seek by rememberUpdatedState(ringSeek)
    val reportMotion by rememberUpdatedState(onDragMotion)
    val previewRing by rememberUpdatedState(onRingPreview)
    val cancelRing by rememberUpdatedState(onRingCancel)
    var dragX by remember(identity){mutableFloatStateOf(0f)}
    var dragY by remember(identity){mutableFloatStateOf(0f)}
    var dragging by remember(identity){mutableStateOf(false)}
    val x by animateFloatAsState(dragX,if(dragging)snap() else spring(dampingRatio=.78f,stiffness=Spring.StiffnessMedium),label="gesture x")
    val y by animateFloatAsState(dragY,if(dragging)snap() else spring(dampingRatio=.78f,stiffness=Spring.StiffnessMedium),label="gesture y")
    var pulse by remember(identity){mutableIntStateOf(0)}
    val pop=remember(identity){Animatable(1f)}
    LaunchedEffect(pulse) {
        if(pulse>0){pop.snapTo(.95f);pop.animateTo(1f,spring(dampingRatio=.48f,stiffness=Spring.StiffnessMedium))}
    }
    if(enabled.isEmpty() && !like && !hasRing)return this
    return this.pointerInput(identity,enabled,like,hasRing) {
        var lastTap=-1L
        var lastPoint=Offset.Zero
        val maxOffset=56.dp.toPx()
        val threshold=48.dp.toPx()
        fun fraction(p:Offset)=vinylSeekFraction(p.x,p.y,size.width.toFloat(),size.height.toFloat())
        try {
            awaitEachGesture {
                val down=awaitFirstDown(requireUnconsumed=false)
                val ring=hasRing && isVinylSeekRing(down.position.x,down.position.y,size.width.toFloat(),size.height.toFloat())
                var locked:PlayerGesture?=null
                var ringCommitted=false
                var moved=false
                var valid=true
                var total=Offset.Zero
                try {
                    if(ring)previewRing?.invoke(fraction(down.position))
                    while(true) {
                        val event=awaitPointerEvent()
                        val change=event.changes.firstOrNull{it.id==down.id} ?: break
                        if(event.changes.any{it.id!=down.id && it.pressed} || change.isConsumed) {
                            valid=false;break
                        }
                        total+=change.position-change.previousPosition
                        if(total.getDistance()>viewConfiguration.touchSlop)moved=true
                        if(!change.pressed) {
                            if(valid) {
                                if(ring) {
                                    val value=fraction(change.position)
                                    previewRing?.invoke(value)
                                    ringCommitted=true
                                    seek?.invoke(value)
                                    change.consume()
                                    lastTap=-1
                                } else if(locked!=null) {
                                    change.consume()
                                    if(swipeDirection(total.x,total.y,threshold)==locked)action(locked)
                                    lastTap=-1
                                } else if(!moved && like && change.uptimeMillis-down.uptimeMillis<viewConfiguration.longPressTimeoutMillis) {
                                    val elapsed=change.uptimeMillis-lastTap
                                    if(lastTap>=0 && elapsed in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis &&
                                        (change.position-lastPoint).getDistance()<40.dp.toPx()) {
                                        change.consume();lastTap=-1;pulse++;action(PlayerGesture.LIKE)
                                    } else {lastTap=change.uptimeMillis;lastPoint=change.position}
                                } else lastTap=-1
                            }
                            break
                        }
                        if(ring) {
                            change.consume()
                            previewRing?.invoke(fraction(change.position))
                        } else if(!ring && moved) {
                            if(locked==null) {
                                val direction=swipeDirection(total.x,total.y,viewConfiguration.touchSlop)
                                if(direction!=null) {
                                    if(direction !in enabled){valid=false;break}
                                    locked=direction
                                }
                            }
                            if(locked!=null) {
                                change.consume();dragging=true
                                val external=reportMotion
                                if(external!=null) {
                                    val horizontal=locked==PlayerGesture.NEXT || locked==PlayerGesture.PREVIOUS
                                    external(if(horizontal)Offset(total.x,0f) else Offset(0f,total.y.coerceAtLeast(0f)))
                                } else if(animate) {
                                    val horizontal=locked==PlayerGesture.NEXT || locked==PlayerGesture.PREVIOUS
                                    dragX=if(horizontal)(total.x*.32f).coerceIn(-maxOffset,maxOffset) else 0f
                                    dragY=if(!horizontal)(total.y*.32f).coerceIn(-maxOffset,maxOffset) else 0f
                                }
                            }
                        }
                    }
                } finally {
                    if(ring && !ringCommitted)cancelRing?.invoke()
                    if(!valid)lastTap=-1
                    dragging=false;dragX=0f;dragY=0f;reportMotion?.invoke(Offset.Zero)
                }
            }
        } finally {dragging=false;dragX=0f;dragY=0f;reportMotion?.invoke(Offset.Zero)}
    }.graphicsLayer {
        translationX=x;translationY=y
        scaleX=pop.value;scaleY=pop.value
    }
}
