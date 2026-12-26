package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.state.RoomModel
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Duration is edited while idle; only the switch starts or cancels playback's timer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SleepTimerControl(m:RoomModel,modifier:Modifier=Modifier,showHeading:Boolean=true) {
    val active=m.sleepSeconds>0
    val minutes=m.sleepTimerMinutes
    val title=stringResource(R.string.ui_sleep_timer)
    val duration=stringResource(R.string.ui_sleep_timer_duration)
    val status=if(active) stringResource(R.string.ui_valuem_values_remaining,
        (m.sleepSeconds/60).toString(),(m.sleepSeconds%60).toString())
        else stringResource(R.string.ui_valuem,minutes.toString())
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            if(showHeading) {
                Icon(RecordIcons.Sleep,null,tint=Accent,modifier=Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                if(showHeading) Text(title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                Text(status,color=if(active)Accent else Muted,
                    fontSize=if(showHeading)13.sp else 15.sp,fontWeight=FontWeight.Medium)
            }
            LiquidGlassSwitch(checked=active,onCheckedChange={enabled->
                m.startSleepTimer(if(enabled)m.sleepTimerMinutes else 0)
            },modifier=Modifier.semantics{contentDescription=title})
        }
        Crossfade(targetState=active,animationSpec=tween(220),label="sleep timer mode") { running ->
            Column(Modifier.fillMaxWidth()) {
                if(running) {
                    val fraction=(m.sleepSeconds/(minutes*60f).coerceAtLeast(1f)).coerceIn(0f,1f)
                    val progress by animateFloatAsState(fraction,tween(950,easing=LinearEasing),label="sleep timer progress")
                    Box(Modifier.fillMaxWidth().height(44.dp).padding(horizontal=12.dp),
                        contentAlignment=Alignment.Center) {
                        SleepTimerTrack(progress)
                    }
                } else {
                    val interaction=remember{MutableInteractionSource()}
                    val pressed by interaction.collectIsPressedAsState()
                    val dragged by interaction.collectIsDraggedAsState()
                    val thumbSize by animateDpAsState(if(pressed || dragged)20.dp else 16.dp,
                        tween(140),label="timer thumb")
                    Slider(value=minutes.coerceIn(5,60).toFloat(),
                        onValueChange=rememberHapticSliderChange(minutes.toFloat(),5f..60f,10){m.selectSleepTimerMinutes(it.roundToInt())},
                        valueRange=5f..60f,steps=10,enabled=!active,interactionSource=interaction,
                        modifier=Modifier.fillMaxWidth().height(44.dp).semantics{contentDescription=duration},
                        thumb={
                            Box(Modifier.size(24.dp,44.dp),contentAlignment=Alignment.Center) {
                                Box(Modifier.size(thumbSize).clip(CircleShape).background(Accent))
                            }
                        },
                        track={state->
                            Box(Modifier.fillMaxWidth().height(44.dp),contentAlignment=Alignment.Center) {
                                SleepTimerTrack((state.value-5f)/55f)
                            }
                        })
                }
                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.ui_valuem,if(running)"0" else "5"),color=Muted,fontSize=11.sp)
                    Text(stringResource(R.string.ui_valuem,if(running)minutes.toString() else "60"),color=Muted,fontSize=11.sp)
                }
            }
        }
    }
}

@Composable
private fun SleepTimerTrack(fraction:Float) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Ink.copy(alpha=.12f))) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(fraction.coerceIn(0f,1f))
            .fillMaxHeight().clip(CircleShape).background(Accent))
    }
}
