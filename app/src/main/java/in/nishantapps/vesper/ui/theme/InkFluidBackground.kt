package `in`.nishantapps.vesper.ui.theme

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.playback.*

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.withContext
import kotlin.math.*

/** Original artwork samples plus a low-resolution spatial pigment map. */
internal class FluidPigment(val colors: IntArray, val map: IntArray)

internal fun extractFluidPigment(image: ImageBitmap): FluidPigment {
    val pixels = image.toPixelMap()
    val width = min(128, image.width)
    val height = min(128, image.height)
    val counts = IntArray(4096)
    val samples = IntArray(4096)
    val mapCount = IntArray(144)
    val sums = IntArray(144 * 3)
    for (y in 0 until height) for (x in 0 until width) {
        val c = pixels[x * image.width / width, y * image.height / height].toArgb()
        if (c ushr 24 < 128) continue
        val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        val bin = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
        if (counts[bin]++ == 0) samples[bin] = c or 0xff000000.toInt()
        val cell = (y * 12 / height) * 12 + x * 12 / width
        mapCount[cell]++
        sums[cell*3] += r; sums[cell*3+1] += g; sums[cell*3+2] += b
    }
    val bins = counts.indices.filter { counts[it] > 0 }.sortedByDescending { counts[it] }
    val chosen = mutableListOf<Int>()
    if (bins.isNotEmpty()) {
        chosen += samples[bins.first()]
        val distances = FloatArray(4096) { Float.POSITIVE_INFINITY }
        repeat(min(18, bins.size) - 1) {
            val last = chosen.last()
            var best = -1; var score = -1f
            for (i in bins) {
                val c = samples[i]
                val dr = (c shr 16 and 255) - (last shr 16 and 255)
                val dg = (c shr 8 and 255) - (last shr 8 and 255)
                val db = (c and 255) - (last and 255)
                distances[i] = min(distances[i], (dr*dr+dg*dg+db*db).toFloat())
                val weight = .35f + .65f * sqrt(counts[i].toFloat() / counts[bins.first()])
                val next = distances[i] * weight
                if (next > score) { score = next; best = i }
            }
            if (best >= 0 && score > 0) chosen += samples[best]
        }
    }
    val colors = chosen.ifEmpty { listOf(0xff000000.toInt()) }.toIntArray()
    val map = IntArray(144) { i ->
        val n = mapCount[i]
        if (n == 0) colors[0] else 0xff000000.toInt() or
            ((sums[i*3]/n) shl 16) or ((sums[i*3+1]/n) shl 8) or (sums[i*3+2]/n)
    }
    return FluidPigment(colors, map)
}

/** One shared, bounded semi-Lagrangian fluid simulation; beats change velocity, never pigment. */
internal class InkFluid(private val w: Int = 80, private val h: Int = 144) {
    private var dye = FloatArray(w*h*3)
    private var buffer = FloatArray(dye.size)
    private val base = FloatArray(dye.size)
    private var incoming = FloatArray(dye.size)
    private var incomingBuffer = FloatArray(dye.size)
    private val incomingBase = FloatArray(dye.size)
    private val falloff = FloatArray(257) { exp(-it / 32f) }
    private val edgeX = FloatArray(w) { sin(PI.toFloat()*it/(w-1)).coerceAtLeast(0f) }
    private val edgeY = FloatArray(h) { sin(PI.toFloat()*it/(h-1)).coerceAtLeast(0f) }
    private val minSide=min(w,h).toFloat()
    private val rowPhase=FloatArray(h) { it.toFloat()/h }
    private val colPhase=FloatArray(w) { it.toFloat()/w }
    private val rowX = FloatArray(h)
    private val colY = FloatArray(w)
    private val ex = FloatArray(3); private val ey = FloatArray(3); private val er = FloatArray(3); private val spin = FloatArray(3)
    private val centersX = floatArrayOf(.22f,.72f,.45f)
    private val centersY = floatArrayOf(.25f,.36f,.61f)
    private val radii = floatArrayOf(.32f,.36f,.28f)
    private val spins = floatArrayOf(.48f,-.43f,.30f)
    private val phases = floatArrayOf(.3f,2.1f,4.3f)
    init { for(i in 0..2) er[i]=(radii[i]*minSide).pow(2) }
    private var fieldTime = 0f
    private var drive = 0f
    private var driftX = 0f
    private var driftY = 0f
    private var fade = 1f
    private var current: FluidPigment? = null
    private var initialized = false
    private var mixingWithBlack = false
    // Broad overlapping waves make black-to-color and color-to-black mixes
    // spread unevenly through the field, instead of uniformly fading a bitmap.
    // Precomputed once; no trigonometry in the per-frame pixel loop.
    private val revealVariation = FloatArray(w*h) { i ->
        val x=(i%w).toFloat()/(w-1)
        val y=(i/w).toFloat()/(h-1)
        .12f*sin(x*6.283f+y*4.2f) + .10f*cos(y*8.1f-x*3.6f)
    }
    private fun mix(a: Float,b: Float,t: Float) = a+(b-a)*t
    // Blend starts immediately and eases gently without a delayed bloom.
    private fun blendWeight(): Float = fade*.7f + fade*fade*(3f-2f*fade)*.3f
    private fun localBlendWeight(pixel:Int,amount:Float):Float =
        if(mixingWithBlack) (amount+revealVariation[pixel]*4f*amount*(1f-amount)).coerceIn(0f,1f)
        else amount
    private fun blackBoundary():Boolean =
        base.all { it==0f } || incomingBase.all { it==0f }

    companion object {
        const val MIX_SECONDS = 4.5f
        private fun mix(a: Float,b: Float,t: Float) = a+(b-a)*t
        private fun channel(color: Int, k: Int) = ((color shr (16-k*8)) and 255)/255f

        /** Prepare the new artwork field outside the animation loop. */
        fun prepareField(pigment: FluidPigment, w: Int = 80, h: Int = 144): FloatArray {
            val seed = FloatArray(w*h*3)
            val colors = pigment.colors
            for (y in 0 until h) for (x in 0 until w) {
                val u = x.toFloat()/(w-1); val v = y.toFloat()/(h-1)
                val t = ((u*.56f+v*.44f)*.995f)*(colors.size-1)
                val lo = t.toInt(); val hi = min(colors.lastIndex,lo+1)
                val px=(u+.09f*sin(v*6.28f)).coerceIn(0f,1f)*11
                val py=(v+.07f*sin(u*6.28f)).coerceIn(0f,1f)*11
                val ix=px.toInt(); val iy=py.toInt(); val ix1=min(11,ix+1); val iy1=min(11,iy+1)
                for (k in 0..2) {
                    val sample = mix(mix(channel(pigment.map[iy*12+ix],k),channel(pigment.map[iy*12+ix1],k),px-ix),
                        mix(channel(pigment.map[iy1*12+ix],k),channel(pigment.map[iy1*12+ix1],k),px-ix),py-iy)
                    seed[(y*w+x)*3+k] = mix(mix(channel(colors[lo],k),channel(colors[hi],k),t-lo),sample,.32f)*mix(.65f,.30f,v)
                }
            }
            // Seed the incoming pigment map using the existing golden-angle placement.
            for (i in 0 until max(12,colors.size)) {
                val phase=i*2.399963f
                val cx=(.5f+cos(phase)*(.18f+i%3*.09f))*(w-1)
                val cy=(.33f+sin(phase)*(.12f+i%3*.065f))*(h-1)
                val r=(.15f+i%4*.025f)*min(w,h)
                val color=colors[i%colors.size]
                for (y in max(0,(cy-r*2.3f).toInt())..min(h-1,(cy+r*2.3f).toInt()))
                    for (x in max(0,(cx-r*2.3f).toInt())..min(w-1,(cx+r*2.3f).toInt())) {
                        val dx=(x-cx)/r; val dy=(y-cy)/r
                        val a=atan2(dy,dx)
                        val lobes=1+.24f*sin(a*3+phase)+.16f*sin(a*5-phase*1.7f)
                        val weight=exp(-(dx*dx+dy*dy)/(lobes*lobes)*2f)*.38f
                        val j=(y*w+x)*3
                        for(k in 0..2) seed[j+k]=mix(seed[j+k],channel(color,k),weight)
                    }
            }
            return seed
        }
    }

    fun change(pigment: FluidPigment?) {
        if (initialized && current === pigment) return
        changePrepared(pigment, pigment?.let { prepareField(it,w,h) })
    }

    fun changePrepared(pigment: FluidPigment?, seed: FloatArray?) {
        if (initialized && (current === pigment || (current != null && pigment != null &&
                current!!.colors.contentEquals(pigment.colors) && current!!.map.contentEquals(pigment.map)))) return
        val hadPigment = initialized && (current != null || transitioning)
        // Interrupted transitions continue from the exact current mixture.
        if (transitioning) {
            val amount = blendWeight()
            for (i in dye.indices) {
                val weight=localBlendWeight(i/3,amount)
                dye[i] = mix(dye[i],incoming[i],weight)
                base[i] = mix(base[i],incomingBase[i],weight)
            }
        }
        current = pigment
        initialized = true
        if (seed == null) incomingBase.fill(0f) else seed.copyInto(incomingBase)
        incomingBase.copyInto(incoming)
        // Treat an empty field as real black pigment, including a first-ever
        // song and a new song after dismissing the entire queue.
        fade = if (hadPigment || pigment!=null) 0f else 1f
        mixingWithBlack=blackBoundary()
        // Keep fieldTime, velocity and beat envelope unchanged.
    }

    fun advance(dt: Float, beat: Float, tiltX: Float = 0f, tiltY: Float = 0f) {
        val before = fade
        fade=(fade+dt/(if(current==null) 2.7f else MIX_SECONDS)).coerceAtMost(1f)
        if(current==null && before>=1f) return
        val target=beat.coerceIn(0f,1f)
        drive=mix(drive,target,1-exp(-dt/if(target>drive).20f else 1.15f))
        val damp = 1f-exp(-dt/.32f)
        driftX = mix(driftX, tiltX.takeIf { it.isFinite() }?.coerceIn(-1f,1f) ?: 0f, damp)
        driftY = mix(driftY, tiltY.takeIf { it.isFinite() }?.coerceIn(-1f,1f) ?: 0f, damp)
        fieldTime+=dt*(1+drive*.30f)
        val motion=(1+drive*.65f)*dt*minSide
        val slow=fieldTime*.18f
        for(i in 0..2) {
            ex[i]=(centersX[i]+sin(slow*.80f+phases[i])*.11f)*(w-1)
            ey[i]=(centersY[i]+cos(slow*.64f+phases[i])*.085f)*(h-1)
            spin[i]=spins[i]*(.88f+.12f*sin(slow+phases[i]))*(1+drive*2.9f)
        }
        for(y in 0 until h) rowX[y]=sin(rowPhase[y]*6.3f+slow)*.019f+sin(rowPhase[y]*12.6f-slow*.55f)*.008f
        for(x in 0 until w) colY[x]=cos(colPhase[x]*6.3f-slow*.75f)*.018f+cos(colPhase[x]*9.4f+slow*.5f)*.007f
        val relax=1-exp(-dt*.024f)
        val mixing=before<1f
        for(y in 0 until h) for(x in 0 until w) {
            // Taper the motion near walls to keep pigment inside the canvas.
            var vx=rowX[y]+driftX*.24f*edgeX[x]
            var vy=colY[x]+driftY*.24f*edgeY[y]
            for(e in 0..2) {
                val dx=x-ex[e]; val dy=y-ey[e]
                val q=(dx*dx+dy*dy)/er[e]
                if(q<=8f) {
                    val a=spin[e]*falloff[(q*32).toInt().coerceIn(0,256)]
                    vx-=dy/minSide*a; vy+=dx/minSide*a
                }
            }
            val sx=(x-vx*motion).coerceIn(0f,w-1.001f); val sy=(y-vy*motion).coerceIn(0f,h-1.001f)
            val ix=sx.toInt(); val iy=sy.toInt(); val fx=sx-ix; val fy=sy-iy
            val a=(iy*w+ix)*3; val b=a+3; val c=a+w*3; val d=c+3; val j=(y*w+x)*3
            // Both pigments travel through exactly the same velocity field.
            for(k in 0..2) {
                buffer[j+k]=mix(mix(mix(dye[a+k],dye[b+k],fx),mix(dye[c+k],dye[d+k],fx),fy),base[j+k],relax)
                if (mixing) {
                    incomingBuffer[j+k]=mix(mix(mix(incoming[a+k],incoming[b+k],fx),
                        mix(incoming[c+k],incoming[d+k],fx),fy),incomingBase[j+k],relax)
                }
            }
        }
        val previous=dye; dye=buffer; buffer=previous
        if (before < 1f) {
            val next=incoming; incoming=incomingBuffer; incomingBuffer=next
            // The destination field has already been flowing; do not snap back to its seed.
            if (fade >= 1f) adoptIncoming()
        }
    }

    private fun adoptIncoming() {
        val previous=dye; dye=incoming; incoming=previous
        incomingBase.copyInto(base)
    }

    fun finishTransition() {
        if (transitioning) adoptIncoming()
        fade = 1f
    }
    val transitioning: Boolean get() = fade < 1f
    internal fun pixels(): IntArray = fillPixels(IntArray(w*h))
    private fun byte(value:Float)=(value*255f).toInt().coerceIn(0,255)
    internal fun fillPixels(output:IntArray,darkAmount:Float=0f):IntArray {
        require(output.size==w*h)
        val amount=blendWeight()
        val mixing=transitioning
        val dark=darkAmount>.001f
        var j=0
        for(i in output.indices) {
            val color=if(mixing) {
                val weight=localBlendWeight(i,amount)
                0xff000000.toInt() or (byte(mix(dye[j],incoming[j],weight)) shl 16) or
                    (byte(mix(dye[j+1],incoming[j+1],weight)) shl 8) or byte(mix(dye[j+2],incoming[j+2],weight))
            } else {
                0xff000000.toInt() or (byte(dye[j]) shl 16) or (byte(dye[j+1]) shl 8) or byte(dye[j+2])
            }
            output[i]=if(dark)darkLiquidColor(color,darkAmount) else color
            j+=3
        }
        return output
    }
    fun checkpoint(): FluidCheckpoint? = current?.let { pigment ->
        FluidCheckpoint(w,h,pigment,dye.copyOf(),base.copyOf(),incoming.copyOf(),incomingBase.copyOf(),
            fieldTime,drive,driftX,driftY,fade)
    }

    fun restore(snapshot: FluidCheckpoint): Boolean {
        if(!snapshot.valid(w,h)) return false
        snapshot.dye.copyInto(dye); snapshot.base.copyInto(base)
        snapshot.incoming.copyInto(incoming); snapshot.incomingBase.copyInto(incomingBase)
        fieldTime=snapshot.time; drive=snapshot.drive; driftX=snapshot.driftX; driftY=snapshot.driftY
        fade=snapshot.fade; current=snapshot.pigment; initialized=true; mixingWithBlack=blackBoundary()
        return true
    }

    private val framePixels=IntArray(w*h)
    // The serialized render coroutine owns this array until the UI copies it.
    fun renderPixels(darkAmount:Float=0f):IntArray=fillPixels(framePixels,darkAmount)
}
