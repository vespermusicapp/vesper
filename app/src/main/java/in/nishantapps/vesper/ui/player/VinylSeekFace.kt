package `in`.nishantapps.vesper.ui.player

import kotlin.math.*

/** Keep the track just outside the record, with a narrow clear gap.
 * The glass lens may straddle the edge as it expands. */
internal const val VINYL_SEEK_RADIUS_FRACTION=.445f
internal fun vinylTrackWidth(side:Float)=min(5f,side*.020f)
internal fun vinylRingGap(side:Float)=min(3f,side*.012f)
internal fun vinylDiscScale(side:Float):Float =
    if(side<=0f)0f else ((side*VINYL_SEEK_RADIUS_FRACTION-vinylTrackWidth(side)/2f-vinylRingGap(side))*2f/(side*.965f))
        .coerceIn(0f,1f)

internal fun vinylThumbDiameter(side:Float,expansion:Float):Float =
    min(18f,side*.065f)+min(12f,side*.025f)*expansion.coerceIn(0f,1f)

internal fun vinylSeekFraction(x:Float,y:Float,width:Float,height:Float):Float {
    val angle=atan2((y-height/2f).toDouble(),(x-width/2f).toDouble())
    return (((angle+PI/2+2*PI)%(2*PI))/(2*PI)).toFloat()
}

/** Keep the disc's visual rotation continuous at the 12 o'clock seam. */
internal fun vinylSeekDelta(previous:Float,next:Float):Float {
    val turns=next.coerceIn(0f,1f)-previous.coerceIn(0f,1f)
    return (when {
        turns>.5f->turns-1f
        turns<-.5f->turns+1f
        else->turns
    })*360f
}
