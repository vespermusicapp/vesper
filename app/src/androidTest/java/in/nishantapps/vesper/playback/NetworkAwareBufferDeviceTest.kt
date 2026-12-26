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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.*
import org.junit.Assert.*

@UnstableApi
class NetworkAwareBufferDeviceTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrumentation.targetContext
    private val id=PlayerId.UNSET
    private var clock=100_000L
    private var network=BufferNetwork(true,true,false,300_000,clock)
    private var enabled=true
    private val remote=MediaItem.fromUri("vesper-yt://track/testfixture")
    private val local=MediaItem.fromUri("file:///generated.wav")
    @Before fun checkIsolatedPackage(){check(context.packageName.endsWith(".cachecheck"))}
    private fun control(secondary:Boolean=false,localCopy:Boolean=false)=NetworkAwareLoadControl(
        {network},{enabled},secondary,
        sourceInfo={PreparedAudioSource(if(localCopy)PlaybackOrigin.LOCAL else PlaybackOrigin.YOUTUBE,256)},
        now={clock}
    )
    private fun params(item:MediaItem,ms:Long,rebuffer:Boolean=false,speed:Float=1f):LoadControl.Parameters {
        val timeline=SinglePeriodTimeline(120_000_000L,true,false,false,null,item)
        val mediaPeriodId=MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0))
        return LoadControl.Parameters(id,timeline,mediaPeriodId,0,ms*1000,speed,true,rebuffer,C.TIME_UNSET)
    }
    @Test fun loadControlAdaptsToRouteChangesWithoutRecreatingTheAllocator() {
        val c=control()
        c.onPrepared(id)
        try {
            val allocator=c.allocator
            assertTrue(c.shouldContinueLoading(params(remote,40_000)))
            assertFalse(c.shouldContinueLoading(params(remote,60_000)))
            assertFalse(c.shouldContinueLoading(params(remote,45_000)))
            assertTrue(c.shouldContinueLoading(params(remote,29_000)))
            network=network.copy(measuredBps=15_000_000)
            assertTrue(c.shouldContinueLoading(params(remote,30_000)))
            clock+=2_999
            assertTrue(c.shouldContinueLoading(params(remote,30_000)))
            clock+=1
            assertFalse(c.shouldContinueLoading(params(remote,30_000)))
            assertSame(allocator,c.allocator)
        }finally{c.onReleased(id)}
    }
    @Test fun nativePreloadDefersUntilAudibleBufferIsHealthy() {
        val c=control()
        c.onPrepared(id)
        try {
            val next=params(remote,0)
            c.shouldContinueLoading(params(remote,60_000))
            assertFalse(c.shouldContinuePreloading(next.timeline,next.mediaPeriodId,0))
            network=network.copy(measuredBps=10_000_000)
            c.shouldContinueLoading(params(remote,1_000))
            assertFalse(c.shouldContinuePreloading(next.timeline,next.mediaPeriodId,0))
            c.shouldContinueLoading(params(remote,30_000))
            assertFalse(c.shouldContinuePreloading(next.timeline,next.mediaPeriodId,0))
            clock+=3_000
            c.shouldContinueLoading(params(remote,30_000))
            assertTrue(c.shouldContinuePreloading(next.timeline,next.mediaPeriodId,9_000_000))
            assertFalse(c.shouldContinuePreloading(next.timeline,next.mediaPeriodId,10_000_000))
            network=network.copy(metered=true)
            assertTrue(c.shouldContinuePreloading(next.timeline,next.mediaPeriodId,1_000_000))
            assertFalse(c.shouldContinuePreloading(next.timeline,next.mediaPeriodId,2_000_000))
        }finally{c.onReleased(id)}
    }
    @Test fun localDownloadedAndDisabledPathsRetainBaseline() {
        val c=control()
        c.onPrepared(id)
        try {
            assertFalse(c.shouldStartPlayback(params(remote,1_000)))
            assertTrue(c.shouldStartPlayback(params(local,1_000)))
            assertFalse(c.shouldStartPlayback(params(remote,2_000,true)))
            assertTrue(c.shouldStartPlayback(params(remote,5_000,true)))
            enabled=false
            assertTrue(c.shouldStartPlayback(params(remote,1_000)))
            assertFalse(c.shouldContinueLoading(params(remote,30_000)))
        }finally{c.onReleased(id)}
        val copy=control(localCopy=true)
        enabled=true
        copy.onPrepared(id)
        try{assertTrue(copy.shouldStartPlayback(params(remote,1_000)))}finally{copy.onReleased(id)}
    }
    @Test fun secondaryDeckKeepsIndependentRecoveryAndAllocation() {
        val primary=control();val secondary=control(secondary=true)
        primary.onPrepared(id);secondary.onPrepared(id)
        try {
            assertNotSame(primary.allocator,secondary.allocator)
            assertFalse(primary.shouldStartPlayback(params(remote,3_000,true)))
            assertTrue(secondary.shouldStartPlayback(params(remote,3_000,true)))
            assertFalse(secondary.shouldContinueLoading(params(remote,24_000)))
        }finally{primary.onReleased(id);secondary.onReleased(id)}
    }
    @Test fun dataSaverSuppressesRemotePreloadEvenWhenAdaptiveBufferingIsOff() {
        var saving=true
        val c=NetworkAwareLoadControl({network},{false},sourceInfo={
            PreparedAudioSource(PlaybackOrigin.YOUTUBE,256)
        },now={clock},savingData={saving})
        c.onPrepared(id)
        try {
            val r=params(remote,30_000)
            val l=params(local,30_000)
            c.shouldContinueLoading(r)
            assertFalse(c.shouldContinuePreloading(r.timeline,r.mediaPeriodId,0))
            assertTrue(c.shouldContinuePreloading(l.timeline,l.mediaPeriodId,0))
            assertTrue(c.shouldStartPlayback(params(remote,1000)))
            saving=false
            assertTrue(c.shouldContinuePreloading(r.timeline,r.mediaPeriodId,0))
        }finally{c.onReleased(id)}
    }
    // Original silence fixture: no provider account, network, or copyrighted audio.
    private fun wav():ByteArray {
        val rate=16_000
        val pcmBytes=rate*2*2
        return ByteBuffer.allocate(44+pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36+pcmBytes).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(pcmBytes)
            .put(ByteArray(pcmBytes)).array()
    }
    @Test fun actualExoPlayerPreparesAndFinishesGeneratedAudio() {
        val data=wav()
        val done=CountDownLatch(1)
        val error=AtomicReference<PlaybackException?>()
        var player:ExoPlayer?=null
        try {
            instrumentation.runOnMainSync {
                val source=ProgressiveMediaSource.Factory(DataSource.Factory{ByteArrayDataSource(data)})
                    .createMediaSource(MediaItem.Builder().setUri(Uri.parse("vesper-yt://fixture/silence.wav"))
                        .setMimeType("audio/wav").build())
                player=ExoPlayer.Builder(context).setLoadControl(control())
                    .setAudioAttributes(AudioAttributes.DEFAULT,false).build().also{p->
                        p.volume=0f
                        p.addListener(object:Player.Listener {
                            override fun onPlayerError(e:PlaybackException){error.set(e);done.countDown()}
                            override fun onPlaybackStateChanged(state:Int){if(state==Player.STATE_ENDED)done.countDown()}
                        })
                        p.setMediaSource(source)
                        p.prepare()
                        p.play()
                    }
            }
            assertTrue("Generated audio did not finish",done.await(12,TimeUnit.SECONDS))
            assertNull(error.get())
        }finally{instrumentation.runOnMainSync{player?.release()}}
    }
}
