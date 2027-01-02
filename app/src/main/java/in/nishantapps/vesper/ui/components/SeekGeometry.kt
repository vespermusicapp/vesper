package `in`.nishantapps.vesper.ui.components

/** Logical track span from its reference value to the current value; mirrored for RTL. */
internal fun seekFillBounds(fraction:Float,origin:Float=0f,rtl:Boolean=false):Pair<Float,Float> {
    val a=fraction.coerceIn(0f,1f).let{if(rtl)1f-it else it}
    val b=origin.coerceIn(0f,1f).let{if(rtl)1f-it else it}
    return minOf(a,b) to maxOf(a,b)
}
