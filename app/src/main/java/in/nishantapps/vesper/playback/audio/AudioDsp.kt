package `in`.nishantapps.vesper.playback.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

internal val eqFrequencies=listOf(60,250,1000,4000,12000)
private fun dbGain(db:Double)=10.0.pow(db/20.0)

/** -100 is left only, +100 is right only. Center preserves both original levels.
 * Mono and multichannel layouts are left intact rather than assuming speaker mapping. */
internal fun stereoGains(balance:Int):Pair<Double,Double> {
    val pan=balance.coerceIn(-100,100)/100.0
    return (1.0-max(0.0,pan)) to (1.0-max(0.0,-pan))
}

/** Interpolates channel gains over 15 ms, avoiding abrupt jumps while dragging. */
internal class StereoBalance(private val sampleRate:Int,initial:Int) {
    private var target=stereoGains(initial)
    private var left=target.first
    private var right=target.second
    private var leftStep=0.0
    private var rightStep=0.0
    private var remaining=0
    fun set(value:Int) {
        val next=stereoGains(value)
        if(next==target)return
        target=next
        remaining=(sampleRate*.015).toInt().coerceAtLeast(1)
        leftStep=(target.first-left)/remaining
        rightStep=(target.second-right)/remaining
    }
    // Only bypass after the return-to-center ramp is finished.
    val neutral:Boolean get()=remaining==0 && left==1.0 && right==1.0
    fun gain(channel:Int):Double {
        if(channel==0 && remaining>0) {
            left+=leftStep;right+=rightStep
            if(--remaining==0) {left=target.first;right=target.second}
        }
        return if(channel==0)left.coerceIn(0.0,1.0) else right.coerceIn(0.0,1.0)
    }
}

/** Stable peaking filters with per-channel state. Positive bands are relative to
 *  compensating headroom; output is limited and never intentionally amplified above full scale. */
internal class PcmToneEngine(private val sampleRate:Int,private val channels:Int,preferences:AudioPreferences,previous:PcmToneEngine?=null) {
    private class Filter(frequency:Int,db:Int,rate:Int,q:Double) {
        private val a=dbGain(db/2.0)
        private val w=2*PI*frequency/rate
        private val alpha=sin(w)/(2*q)
        private val a0=1+alpha/a
        private val b0=(1+alpha*a)/a0
        private val b1=-2*cos(w)/a0
        private val b2=(1-alpha*a)/a0
        private val a1=b1
        private val a2=(1-alpha/a)/a0
        private var z1=0.0
        private var z2=0.0
        fun next(x:Double):Double {
            val y=b0*x+z1
            z1=b1*x-a1*y+z2
            z2=b2*x-a2*y
            return y
        }
    }
    private val activeBands=preferences.bands.map{it.coerceIn(-6,6)}
    private val shape=preferences.parametric.takeIf{it.enabled} ?: ParametricEq()
    private val usableBands=activeBands.mapIndexedNotNull { i,g ->
        val frequency=shape.frequencies.getOrElse(i){1000}
        if(g==0 || (shape.enabled && frequency>=sampleRate*.49)) null
        else Triple(if(shape.enabled)frequency else frequency.coerceAtMost((sampleRate*.45).toInt()),
            g,shape.qHundredths.getOrElse(i){100}/100.0)
    }
    private val enabled=preferences.equalizer && (usableBands.isNotEmpty() || shape.preampDb<0)
    private val protect=preferences.equalizer && shape.enabled && enabled
    private val leveling=preferences.normalization
    private val filters=Array(channels) {
        if(enabled)usableBands.map{(f,g,q)->Filter(f,g,sampleRate,q)}
        else emptyList()
    }
    private val headroom=if(enabled)dbGain(shape.preampDb-usableBands.sumOf{max(0,it.second)}.toDouble()) else 1.0
    private val target=preferences.levelingTarget
    // Device EQ swaps should not restart an unrelated loudness envelope.
    private val leveler:LoudnessLeveler?=if(leveling)previous?.takeIf{it.sampleRate==sampleRate && it.channels==channels && it.leveling && it.target==target}?.leveler
        ?: LoudnessLeveler(sampleRate,channels,target) else null
    private val peakGuard:LinkedPeakGuard?=if(leveling || protect)previous?.takeIf{it.sampleRate==sampleRate && it.channels==channels}?.peakGuard ?: LinkedPeakGuard(sampleRate) else null
    private val frame=DoubleArray(channels)
    private var channel=0
    private val stereo=if(channels==2)StereoBalance(sampleRate,preferences.balance) else null
    val canBypass:Boolean get()=!enabled && !leveling && (stereo?.neutral != false)
    fun setBalance(value:Int) { stereo?.set(value) }
    fun newTrack(){leveler?.resetMeasurement()}
    private fun process(input:Short):Double {
        val balanceGain=stereo?.gain(channel) ?: 1.0
        var x=input.toDouble()/32768.0
        x*=leveler?.gainForSample(x) ?: 1.0
        if(enabled) {
            x*=headroom
            filters[channel].forEach { x=it.next(x) }
        }
        channel=(channel+1)%channels
        return x*balanceGain
    }
    private fun pcm(x:Double)=(x*32768.0).roundToInt().coerceIn(-32768,32767).toShort()
    /** Single-sample path for mono callers/tests; playback uses the linked frame path. */
    fun sample(input:Short):Short {
        if(!enabled && !leveling && stereo==null)return input
        val x=process(input)
        return pcm(x*(peakGuard?.gainForPeak(abs(x)) ?: 1.0))
    }
    fun processFrame(input:ByteBuffer,output:ByteBuffer) {
        if(peakGuard==null) {
            repeat(channels){output.putShort(sample(input.short))}
            return
        }
        var peak=0.0
        for(i in frame.indices) {
            val x=process(input.short)
            frame[i]=x;peak=max(peak,abs(x))
        }
        val gain=peakGuard?.gainForPeak(peak) ?: 1.0
        for(x in frame)output.putShort(pcm(x*gain))
    }

}

@UnstableApi
internal class ToneProcessor(initial:AudioPreferences):BaseAudioProcessor() {
    @Volatile var preferences=initial
    @Volatile private var trackEpoch=0L
    private var appliedEpoch=0L
    /** Main-thread signal; mutable DSP state remains on the audio thread. */
    fun newTrack(){trackEpoch++}
    private var applied:AudioPreferences?=null
    private var engine:PcmToneEngine?=null
    private var scratch=ByteBuffer.allocate(0)
    override fun onConfigure(inputAudioFormat:AudioProcessor.AudioFormat):AudioProcessor.AudioFormat =
        if(inputAudioFormat.encoding==C.ENCODING_PCM_16BIT)inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    override fun onFlush() { engine=null;applied=null }
    override fun onReset() { onFlush();scratch=ByteBuffer.allocate(0) }
    override fun queueInput(inputBuffer:ByteBuffer) {
        val count=inputBuffer.remaining()
        if(count==0)return
        if(scratch.capacity()<count)scratch=ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder())
        else scratch.clear()
        scratch.put(inputBuffer).flip()
        val output=replaceOutputBuffer(count).order(ByteOrder.nativeOrder())
        val config=preferences
        // Moving the balance slider must not reset the EQ filters or loudness envelope.
        val toneConfig=config.copy(balance=0,quality=QualityPreference.HIGH,skipSilence=false,crossfadeSeconds=0,adaptiveCrossfade=false,levelingTarget=if(config.normalization)config.levelingTarget else LevelingTarget.BALANCED,
            parametric=if(config.equalizer && config.parametric.enabled)config.parametric else ParametricEq())
        if(applied!=toneConfig || engine==null) {
            engine=PcmToneEngine(inputAudioFormat.sampleRate,inputAudioFormat.channelCount,config,engine)
            applied=toneConfig
        }
        val dsp=checkNotNull(engine)
        val epoch=trackEpoch
        if(epoch!=appliedEpoch){dsp.newTrack();appliedEpoch=epoch}
        dsp.setBalance(config.balance)
        val frameBytes=inputAudioFormat.channelCount*2
        // Preserve frame/channel alignment and the alias-safe staging buffer.
        if(dsp.canBypass && frameBytes>0 && count%frameBytes==0) {
            output.put(scratch).flip()
            return
        }
        while(scratch.remaining()>=frameBytes)dsp.processFrame(scratch,output)
        while(scratch.remaining()>=2)output.putShort(dsp.sample(scratch.short))
        if(scratch.hasRemaining())output.put(scratch.get())
        output.flip()
    }
}
