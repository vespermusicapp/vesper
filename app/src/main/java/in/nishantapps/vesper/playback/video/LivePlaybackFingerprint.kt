package `in`.nishantapps.vesper.playback.video

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeMap
import kotlin.math.abs

internal data class LiveFingerprintKey(val account:String,val trackId:String,val choice:String?)
internal data class LiveFingerprintBinding(val key:LiveFingerprintKey,val positionMs:Long,val atMs:Long,val speed:Float)

/** A bounded, process-local store of spectral features only. No PCM, lyrics, or URLs are persisted. */
internal object LivePlaybackFingerprints {
    @Volatile var requested:LiveFingerprintKey?=null; private set
    @Volatile var binding:LiveFingerprintBinding?=null; private set
    private val frames=TreeMap<Long,FloatArray?>()
    @Synchronized fun request(key:LiveFingerprintKey) {
        if(requested!=key){frames.clear();requested=key}
    }
    @Synchronized fun stop(key:LiveFingerprintKey?=null) {
        if(key==null || key==requested){requested=null;frames.clear()}
    }
    fun bind(value:LiveFingerprintBinding?){binding=value}
    @Synchronized fun publish(key:LiveFingerprintKey,value:AudioFingerprint) {
        if(requested!=key)return
        value.frames.forEachIndexed{i,frame->frames[value.startMs+i*FINGERPRINT_FRAME_MS]=frame}
        while(frames.size>240)frames.pollFirstEntry()
    }
    @Synchronized fun recent(key:LiveFingerprintKey):AudioFingerprint? {
        if(requested!=key)return null
        // Choose a recent contiguous run; a seek must never join unrelated timestamps.
        var end:Long?=null;val run=ArrayList<Pair<Long,FloatArray?>>()
        for((time,frame) in frames.descendingMap()) {
            if(end!=null && end-time!=FINGERPRINT_FRAME_MS) {
                if(run.size>=FAST_MATCH_FRAMES)break
                run.clear()
            }
            run.add(time to frame);end=time
            if(run.size>=80)break
        }
        if(run.size<FAST_MATCH_FRAMES)return null
        val ordered=run.asReversed()
        return AudioFingerprint(ordered.first().first,ordered.map{it.second})
    }
}

/** Read only the primary player's decoded PCM, before EQ or speed processing; forward it unchanged. */
@OptIn(UnstableApi::class)
internal class LiveFingerprintSink(delegate:AudioSink):ForwardingAudioSink(delegate) {
    private val worker=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private var rate=0;private var channels=0;private var bytes=0
    private var offsetUs=0L
    private var lastBuffer:ByteBuffer?=null;private var lastTimeUs=Long.MIN_VALUE
    private var key:LiveFingerprintKey?=null
    private var window:FingerprintWindow?=null
    private var lastEndUs:Long?=null
    override fun configure(inputFormat:Format,specifiedBufferSize:Int,outputChannels:IntArray?) {
        super.configure(inputFormat,specifiedBufferSize,outputChannels)
        rate=inputFormat.sampleRate;channels=inputFormat.channelCount
        bytes=if(inputFormat.sampleMimeType==MimeTypes.AUDIO_RAW) when(inputFormat.pcmEncoding) {
            C.ENCODING_PCM_16BIT->2;C.ENCODING_PCM_FLOAT->4;else->0
        } else 0
        clearWindow()
    }
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs:Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        val next=outputStreamOffsetUs.takeUnless{it==C.TIME_UNSET} ?: 0L
        if(next!=offsetUs){offsetUs=next;clearWindow()}
    }
    private fun clearWindow(){key=null;window=null;lastEndUs=null;lastBuffer=null;lastTimeUs=Long.MIN_VALUE}
    override fun flush(){clearWindow();super.flush()}
    override fun reset(){clearWindow();super.reset()}
    override fun handleBuffer(buffer:ByteBuffer,presentationTimeUs:Long,encodedAccessUnitCount:Int):Boolean {
        if(buffer!==lastBuffer || presentationTimeUs!=lastTimeUs) {
            lastBuffer=buffer;lastTimeUs=presentationTimeUs
            // This observer must never throw into the real player's audio path.
            runCatching{observe(buffer,presentationTimeUs-offsetUs)}
        }
        return super.handleBuffer(buffer,presentationTimeUs,encodedAccessUnitCount)
    }
    private fun observe(buffer:ByteBuffer,timeUs:Long) {
        val current=LivePlaybackFingerprints.requested
        val bound=LivePlaybackFingerprints.binding
        if(current==null || bound?.key!=current || rate<=0 || channels<=0 || bytes==0) {
            window=null;key=null;lastEndUs=null;return
        }
        // A gapless transition/seek may reach the decoder before the main-thread item event.
        // Only accept timestamps around the currently identified audible item.
        val elapsed=(SystemClock.elapsedRealtime()-bound.atMs).coerceAtLeast(0L)
        val expected=bound.positionMs+elapsed*bound.speed
        if(timeUs<0 || abs(timeUs/1000.0-expected)>3_500.0) {window=null;lastEndUs=null;return}
        if(key!=current || lastEndUs?.let{abs(timeUs-it)>300_000L}==true) {
            key=current;window=null
        }
        val pcm=buffer.duplicate().order(ByteOrder.nativeOrder())
        val start=pcm.position();val count=pcm.remaining()/(bytes*channels)
        if(count<=0)return
        val endUs=timeUs+count*1_000_000L/rate
        var w=window ?: FingerprintWindow((timeUs/100_000L)*100L,2_000L)
        while(true) {
            val done=w.add(timeUs,rate,channels,count){i,c->
                val position=start+(i*channels+c)*bytes
                if(bytes==4)pcm.getFloat(position) else pcm.getShort(position)/32768f
            }
            if(!done){window=w;break}
            val finished=w
            worker.launch {LivePlaybackFingerprints.publish(current,finished.fingerprint())}
            val next=w.startMs+2_000L
            if(next*1000L>=endUs){window=null;break}
            w=FingerprintWindow(next,2_000L)
        }
        lastEndUs=endUs
    }
}
