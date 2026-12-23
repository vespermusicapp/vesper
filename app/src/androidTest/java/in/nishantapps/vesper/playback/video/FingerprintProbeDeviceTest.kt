package `in`.nishantapps.vesper.playback.video

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

@UnstableApi
class FingerprintProbeDeviceTest {
    @Test fun decodesSilentFixtureAndAlignsActualTimestamps()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val rate=16000
        val samples=ShortArray(rate*16)
        val random=Random(21)
        val tones=List(160){List(5){110+random.nextInt(2400)}}
        for(i in samples.indices) {
            val t=i.toDouble()/rate
            samples[i]=(tones[i/(rate/10)].sumOf{sin(2*PI*it*t)}*5000).toInt().toShort()
        }
        fun file(name:String,data:ShortArray):File {
            val bytes=ByteBuffer.allocate(44+data.size*2).order(ByteOrder.LITTLE_ENDIAN)
            bytes.put("RIFF".toByteArray()).putInt(36+data.size*2).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2)
                .putShort(2).putShort(16).put("data".toByteArray()).putInt(data.size*2)
            data.forEach{bytes.putShort(it)}
            return File.createTempFile(name,".wav",context.cacheDir).apply{writeBytes(bytes.array())}
        }
        val original=file("fp-original",samples)
        val video=file("fp-video",ShortArray(rate*3)+samples)
        try {
            val factory=ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            fun source(f:File)=factory.createMediaSource(MediaItem.fromUri(Uri.fromFile(f)))
            val a=withTimeout(12_000L){captureFingerprint(context,source(original),2000L,12_000L)}
            val b=withTimeout(12_000L){captureFingerprint(context,source(video),1000L,17_000L)}
            val anchors=fingerprintMatches(a,b)
            assertTrue("Expected decoded PCM landmarks",anchors.isNotEmpty())
            assertTrue(anchors.all{abs(it.videoMs-it.audioMs-3000L)<=100L})
        } finally {original.delete();video.delete()}
    }
}
