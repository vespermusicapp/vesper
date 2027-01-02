package `in`.nishantapps.vesper.ui.player

import kotlin.math.*

internal data class DiscMotion(val x:Float,val y:Float,val rotation:Float)

/** Signed position along the transition: negative left, positive right.
 * A downward curve and matching rolling angle keep both sides symmetric. */
internal fun discMotion(stage:Float,width:Float,height:Float,vinyl:Boolean):DiscMotion {
    val x=stage*width*1.12f
    val y=if(vinyl)stage*stage*height*.44f else 0f
    val rotation=if(vinyl)x/(min(width,height)/2f).coerceAtLeast(1f)*180f/PI.toFloat() else 0f
    return DiscMotion(x,y,rotation)
}
