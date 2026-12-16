package `in`.nishantapps.vesper.playback

import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.*
import org.junit.Assert.*

/** Real player + synthetic transport failures; never toggle the user's Wi-Fi. */
@UnstableApi
class NetworkRecoveryDeviceTest {
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrument.targetContext
    private var player:ExoPlayer?=null
    private var recovery:NetworkRecovery?=null
    private var online=false
    private var revision=1L
    private var enabled=true
    private val opens=AtomicInteger()
    private val attempts=AtomicInteger()
    private val failed=CountDownLatch(1)
    private val ended=CountDownLatch(1)
    private var restoredPosition=-1L
    private var failedPosition=-1L
    private var restoredIndex=-1
    private var accepted=false
    @Before fun setup(){check(context.packageName.endsWith(".cachecheck"))}
    @After fun close(){instrument.runOnMainSync{recovery?.close();player?.release()}}
    private fun wav():ByteArray {
        val rate=16000
        val n=rate*2*2
        return ByteBuffer.allocate(44+n).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36+n).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(n).put(ByteArray(n)).array()
    }
    private fun start() {
        val data=wav()
        instrument.runOnMainSync {
            val media=MediaItem.Builder().setMediaId("fixture")
                .setUri(Uri.parse("vesper-yt://fixture/recovery.wav")).setMimeType("audio/wav").build()
            val factory=DataSource.Factory {
                val raw=ByteArrayDataSource(data)
                object:DataSource by raw {
                    override fun open(dataSpec:DataSpec):Long {
                        if(opens.incrementAndGet()==1)throw MediaTransientFailure()
                        return raw.open(dataSpec)
                    }
                }
            }
            val source=ProgressiveMediaSource.Factory(factory)
                .setLoadErrorHandlingPolicy(object:DefaultLoadErrorHandlingPolicy(){
                    override fun getRetryDelayMsFor(info:LoadErrorHandlingPolicy.LoadErrorInfo)=C.TIME_UNSET
                }).createMediaSource(media)
            val p=ExoPlayer.Builder(context).setAudioAttributes(AudioAttributes.DEFAULT,false).build()
            player=p
            p.volume=0f
            p.setMediaSource(source,500L)
            val coordinator=NetworkRecovery(p,{online},{enabled},{_,r->r==revision},{revision},
                retry={_,index,position->
                    attempts.incrementAndGet();restoredPosition=position;restoredIndex=index
                    p.stop();p.seekTo(index,position);p.prepare()
                })
            recovery=coordinator
            p.addListener(object:Player.Listener{
                override fun onPlayerError(error:PlaybackException){
                    failedPosition=p.currentPosition
                    accepted=coordinator.request(error)
                    failed.countDown()
                }
                override fun onPlaybackStateChanged(state:Int){if(state==Player.STATE_ENDED)ended.countDown()}
            })
            p.prepare();p.play()
        }
        assertTrue("Expected synthetic source failure",failed.await(8,TimeUnit.SECONDS))
        assertTrue("Recovery request accepted",accepted)
    }
    @Test fun waitsOfflineAndResumesAtOriginalPosition() {
        start()
        assertFalse(ended.await(1300,TimeUnit.MILLISECONDS))
        assertEquals(1,opens.get())
        assertEquals(0,attempts.get())
        instrument.runOnMainSync{online=true;recovery?.networkChanged()}
        assertTrue("Player should finish after reconnect",ended.await(8,TimeUnit.SECONDS))
        assertEquals(1,attempts.get())
        assertEquals(failedPosition,restoredPosition)
        assertEquals(0,restoredIndex)
        instrument.runOnMainSync{assertEquals("fixture",player?.currentMediaItem?.mediaId)}
    }
    @Test fun pauseCancelsRecovery() {
        start()
        instrument.runOnMainSync{player?.pause();online=true;recovery?.networkChanged()}
        assertFalse(ended.await(1500,TimeUnit.MILLISECONDS))
        assertEquals(0,attempts.get())
        instrument.runOnMainSync{assertFalse(player!!.playWhenReady)}
    }
    @Test fun changedAccountCancelsRecovery() {
        start()
        instrument.runOnMainSync{revision++;online=true;recovery?.networkChanged()}
        assertFalse(ended.await(1500,TimeUnit.MILLISECONDS))
        assertEquals(0,attempts.get())
    }
    @Test fun disabledRecoveryCancelsPendingRequest() {
        start()
        instrument.runOnMainSync{enabled=false;online=true;recovery?.networkChanged()}
        assertFalse(ended.await(1500,TimeUnit.MILLISECONDS))
        assertEquals(0,attempts.get())
    }
}
