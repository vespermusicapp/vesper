package `in`.nishantapps.vesper.playback.audio

import kotlin.math.*

/** Relative response of the same peaking filters as PcmToneEngine, before
 * automatic headroom, preamp, and dynamic normalization. */
internal fun eqResponseDb(audio:AudioPreferences,hz:Double,sampleRate:Int):Double {
    if(!audio.equalizer || hz<=0 || hz>=sampleRate*.5)return 0.0
    val shape=audio.parametric.takeIf{it.enabled} ?: ParametricEq()
    val w=2*PI*hz/sampleRate
    return audio.bands.take(5).mapIndexed { i,raw ->
        val gain=raw.coerceIn(-6,6)
        val f=shape.frequencies[i]
        if(gain==0 || (shape.enabled && f>=sampleRate*.49)) 0.0 else {
            val center=if(shape.enabled)f else f.coerceAtMost((sampleRate*.45).toInt())
            val w0=2*PI*center/sampleRate
            val a=10.0.pow(gain/40.0)
            val alpha=sin(w0)/(2*(shape.qHundredths[i]/100.0))
            val real=cos(w)-cos(w0)
            val imag=alpha*sin(w)
            10*log10((real*real+imag*imag*a*a)/(real*real+imag*imag/(a*a)))
        }
    }.sum()
}
