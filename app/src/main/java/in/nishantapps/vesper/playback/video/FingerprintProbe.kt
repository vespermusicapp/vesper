package `in`.nishantapps.vesper.playback.video

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.cancelAndJoin
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decode only audio through the normal Media3 source pipeline. The sink consumes PCM in memory,
 * never creates an AudioTrack, requests audio focus, or plays a second copy of the song.
 */
@OptIn(UnstableApi::class)
private class FingerprintSink(context:Context,private val window:FingerprintWindow,
    private val completed:CompletableDeferred<Unit>):ForwardingAudioSink(DefaultAudioSink.Builder(context).build()) {
    private var rate=0
    private var channels=0
    private var bytes=2
    private var offsetUs=0L
    private var positionUs=AudioSink.CURRENT_POSITION_NOT_SET
    private var ended=false
    override fun getFormatSupport(format:Format):Int =
        if(format.sampleMimeType==MimeTypes.AUDIO_RAW && format.pcmEncoding in setOf(C.ENCODING_PCM_16BIT,C.ENCODING_PCM_FLOAT))
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY else AudioSink.SINK_FORMAT_UNSUPPORTED
    override fun supportsFormat(format:Format)=getFormatSupport(format)!=AudioSink.SINK_FORMAT_UNSUPPORTED
    override fun configure(inputFormat:Format,specifiedBufferSize:Int,outputChannels:IntArray?) {
        rate=inputFormat.sampleRate;channels=inputFormat.channelCount
        bytes=if(inputFormat.pcmEncoding==C.ENCODING_PCM_FLOAT)4 else 2
    }
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs:Long) { offsetUs=outputStreamOffsetUs.takeUnless{it==C.TIME_UNSET} ?: 0L }
    override fun handleBuffer(buffer:ByteBuffer,presentationTimeUs:Long,encodedAccessUnitCount:Int):Boolean {
        if(rate<=0 || channels<=0) {buffer.position(buffer.limit());return true}
        val pcm=buffer.duplicate().order(ByteOrder.nativeOrder())
        val start=pcm.position()
        val frames=pcm.remaining()/(bytes*channels)
        if(!completed.isCompleted) {
            val done=window.add(presentationTimeUs-offsetUs,rate,channels,frames){i,c->
                val pos=start+(i*channels+c)*bytes
                if(bytes==4)pcm.getFloat(pos) else pcm.getShort(pos)/32768f
            }
            if(done)completed.complete(Unit)
        }
        positionUs=presentationTimeUs+frames*1_000_000L/rate
        buffer.position(buffer.limit())
        return true
    }
    override fun getCurrentPositionUs(sourceEnded:Boolean)=positionUs
    override fun hasPendingData()=false
    override fun isEnded()=ended
    override fun playToEndOfStream(){ended=true;completed.complete(Unit)}
    override fun play(){}
    override fun pause(){}
    override fun flush(){positionUs=AudioSink.CURRENT_POSITION_NOT_SET;ended=false}
    override fun reset(){flush()}
}

@OptIn(UnstableApi::class)
internal suspend fun captureFingerprint(context:Context,source:MediaSource,startMs:Long,lengthMs:Long,
    onProgress:(suspend (AudioFingerprint)->Boolean)?=null):AudioFingerprint {
    // Creation and release stay on the application looper; PCM capture runs on Media3's decode thread.
    return withContext(Dispatchers.Main.immediate) { coroutineScope {
        val window=FingerprintWindow(startMs,lengthMs)
        val completed=CompletableDeferred<Unit>()
        val renderers=object:DefaultRenderersFactory(context) {
            override fun buildAudioSink(context:Context,enableFloatOutput:Boolean,enableAudioTrackPlaybackParams:Boolean):AudioSink =
                FingerprintSink(context,window,completed)
        }
        val selector=DefaultTrackSelector(context).apply {
            setParameters(buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true))
        }
        val loadControl=DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000,6_000,250,500).build()
        val player=ExoPlayer.Builder(context,renderers).setTrackSelector(selector)
            .setLoadControl(loadControl).build()
        val progress=onProgress?.let{report->launch(Dispatchers.Default) {
            val frames=ArrayList<FloatArray?>()
            while(isActive && !completed.isCompleted) {
                val through=window.availableFrames
                if(through-frames.size>=10) {
                    frames.addAll(window.fingerprint(frames.size,through).frames)
                    if(frames.size>=FAST_MATCH_FRAMES && report(AudioFingerprint(startMs,frames.toList()))) {
                        completed.complete(Unit)
                        break
                    }
                }
                delay(120L)
            }
        }}
        try {
            player.addListener(object:Player.Listener {
                override fun onPlayerError(error:PlaybackException){completed.completeExceptionally(error)}
                override fun onPlaybackStateChanged(state:Int){if(state==Player.STATE_ENDED)completed.complete(Unit)}
            })
            player.setMediaSource(source,startMs)
            player.prepare()
            player.play()
            completed.await()
        } finally {player.release();progress?.cancel()}
        progress?.join()
        withContext(Dispatchers.Default){window.fingerprint(0,window.availableFrames)}
    } }
}
