package `in`.nishantapps.vesper.ui.components

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import kotlin.math.roundToInt

/** One detent per discrete step, or 20 virtual detents for continuous controls.
 * Rate limiting avoids a sustained buzz on fast drags. */
internal class SliderHapticGate {
    private var lastTick:Long?=null
    private var lastInputAt:Long?=null
    private var lastFrom:Int?=null
    private var lastTo:Int?=null

    fun shouldTick(previous:Float,next:Float,range:ClosedFloatingPointRange<Float>,steps:Int,now:Long):Boolean {
        val span=range.endInclusive.toDouble()-range.start.toDouble()
        if(!span.isFinite() || span<=0.0 || !previous.isFinite() || !next.isFinite())return false
        val segments=if(steps>0)steps.toLong().plus(1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else 20
        fun bucket(value:Float)=(((value.toDouble()-range.start.toDouble())/span).coerceIn(0.0,1.0)*segments).roundToInt()
        val from=bucket(previous)
        val to=bucket(next)
        val duplicate=lastFrom==from && lastTo==to && lastInputAt?.let{now-it<250L}==true
        lastFrom=from
        lastTo=to
        lastInputAt=now
        if(from==to || duplicate || lastTick?.let{now-it<45L}==true)return false
        lastTick=now
        return true
    }
}

/** Only invoke from a user gesture or accessibility value-change callback. */
@Composable
internal fun rememberSliderHapticTick():(Float,Float,ClosedFloatingPointRange<Float>,Int)->Unit {
    val view=LocalView.current
    val gate=remember(view){SliderHapticGate()}
    val output=remember(view){SliderHapticOutput(view)}
    return remember(gate,output) {
        { previous,next,range,steps ->
            if(gate.shouldTick(previous,next,range,steps,SystemClock.uptimeMillis())) {
                output.tick(discrete=steps>0)
            }
            Unit
        }
    }
}

@Composable
internal fun rememberHapticSliderChange(value:Float,valueRange:ClosedFloatingPointRange<Float> =0f..1f,
    steps:Int=0,onValueChange:(Float)->Unit):(Float)->Unit {
    val tick=rememberSliderHapticTick()
    val current by rememberUpdatedState(value)
    val range by rememberUpdatedState(valueRange)
    val stepCount by rememberUpdatedState(steps)
    val change by rememberUpdatedState(onValueChange)
    return remember(tick) {
        { next ->
            tick(current,next,range,stepCount)
            change(next)
        }
    }
}
