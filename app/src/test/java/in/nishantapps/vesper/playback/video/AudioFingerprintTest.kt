package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class AudioFingerprintTest {
    // Original synthetic tones only; vary the frequency mix every short interval to make unique landmarks.
    private fun recording(seconds:Int=24,seed:Int=7):FloatArray {
        val rate=8_000
        val random=Random(seed)
        val tones=List(seconds*10){FloatArray(5){(110+random.nextInt(2400)).toFloat()}}
        var phase=0.0
        return FloatArray(seconds*rate){i->
            val frequencies=tones[i/800]
            val t=i.toDouble()/rate
            var value=0.0
            for(f in frequencies)value+=sin(2*PI*f*t)
            (value*.11).toFloat()
        }
    }
    private fun fingerprint(pcm:FloatArray,start:Long=0):AudioFingerprint {
        val window=FingerprintWindow(start,pcm.size/8L)
        window.add(start*1000,8000,1,pcm.size){i,_->pcm[i]}
        return window.fingerprint()
    }
    @Test fun identifiesInsertedIntroAndGainChange() {
        val audio=recording()
        val intro=recording(7,18)
        val video=intro+audio.map{it*.55f}.toFloatArray()+recording(3,41)
        val matches=fingerprintMatches(fingerprint(audio),fingerprint(video))
        assertTrue("Expected matching spectral landmarks",matches.size>=2)
        assertTrue(matches.all{abs((it.videoMs-it.audioMs)-7000L)<=100L})
        val map=AudioVideoAlignment(matches)
        assertEquals(17_000L,map.audioToVideo(10_000L),100L)
        assertEquals(10_000L,map.videoToAudio(17_000L),100L)
        assertTrue(map.videoToAudio(0)<0)
    }
    @Test fun identifiesSeparateOffsetClustersAcrossAnInsertedScene() {
        val audio=recording(36)
        val at=14*8000
        val video=recording(3,50)+audio.copyOfRange(0,at)+recording(5,51)+audio.copyOfRange(at,audio.size)
        val matches=fingerprintMatches(fingerprint(audio),fingerprint(video))
        assertTrue("Expected landmarks before scene",matches.any{abs(it.videoMs-it.audioMs-3000)<=100})
        assertTrue("Expected landmarks after scene",matches.any{abs(it.videoMs-it.audioMs-8000)<=100})
        assertTrue(matches.zipWithNext().all{(a,b)->a.audioMs<b.audioMs && a.videoMs<b.videoMs})
    }
    @Test fun rejectsDifferentRecordingAndSilence() {
        val audio=fingerprint(recording())
        assertTrue(fingerprintMatches(audio,fingerprint(recording(31,101))).isEmpty())
        assertTrue(fingerprintMatches(audio,fingerprint(FloatArray(32*8000))).isEmpty())
    }
    @Test fun supportsNegativeOffsetsAndPiecewiseDrift() {
        val map=AudioVideoAlignment(listOf(FingerprintAnchor(10_000,7_000),
            FingerprintAnchor(40_000,37_000),FingerprintAnchor(80_000,79_000)))
        assertEquals(37_000L,map.audioToVideo(40_000))
        assertEquals(79_000L,map.audioToVideo(80_000))
        assertEquals(60_000L,map.videoToAudio(map.audioToVideo(60_000)),1L)
        assertEquals(-3_000L,map.audioToVideo(0))
    }
    @Test fun usesAbsoluteDecoderTimestampsForSparseWindows() {
        val reference=fingerprint(recording(),60_000L)
        val video=fingerprint(recording(),63_000L)
        val matches=fingerprintMatches(reference,video)
        assertTrue(matches.size>=2)
        assertTrue(matches.all{it.videoMs-it.audioMs==3000L})
    }
    @Test fun indexedShortWindowFindsOffsetBeforeLongVideoFinishes() {
        val song=recording(7,15)
        val video=recording(4,99)+song.map{it*.65f}.toFloatArray()
        val partial=fingerprint(video.copyOfRange(0,10*8000))
        val found=indexedFingerprintMatches(fingerprint(song),partial)
        assertTrue("Short indexed match",found.isNotEmpty())
        assertTrue(found.all{abs(it.videoMs-it.audioMs-4000)<=100})
    }
    @Test fun indexedMatcherRejectsWrongSongAndRepeatedAmbiguousWindow() {
        val song=recording(7,15)
        assertTrue(indexedFingerprintMatches(fingerprint(song),fingerprint(recording(15,91))).isEmpty())
        assertTrue(indexedFingerprintMatches(fingerprint(song),fingerprint(song+song)).isEmpty())
        assertTrue(indexedFingerprintMatches(fingerprint(FloatArray(7*8000)),fingerprint(song)).isEmpty())
    }
    @Test fun completedPrefixesPreserveAbsoluteTimestampAndOnlyCompletedFrames() {
        val pcm=recording(7)
        val window=FingerprintWindow(55_000,7_000)
        window.add(55_000_000,8000,1,3*8000){i,_->pcm[i]}
        assertEquals(30,window.availableFrames)
        val first=window.fingerprint(0,window.availableFrames)
        window.add(58_000_000,8000,1,4*8000){i,_->pcm[i+3*8000]}
        val rest=window.fingerprint(30,window.availableFrames)
        assertEquals(58_000L,rest.startMs)
        assertEquals(70,first.frames.size+rest.frames.size)
    }
    @Test fun liveStoreReusesOnlyContiguousFramesFromTheRequestedRecording() {
        val key=LiveFingerprintKey("a","yt-track-test","SMALL")
        LivePlaybackFingerprints.request(key)
        try {
            val pcm=recording(7)
            LivePlaybackFingerprints.publish(key,fingerprint(pcm.copyOfRange(0,3*8000),1000))
            assertNull(LivePlaybackFingerprints.recent(key))
            LivePlaybackFingerprints.publish(key,fingerprint(pcm.copyOfRange(3*8000,7*8000),4000))
            assertEquals(70,LivePlaybackFingerprints.recent(key)!!.frames.size)
            assertNull(LivePlaybackFingerprints.recent(key.copy(choice="LARGE")))
            LivePlaybackFingerprints.request(key.copy(trackId="another"))
            assertNull(LivePlaybackFingerprints.recent(key))
        } finally {LivePlaybackFingerprints.stop()}
    }
    private fun assertEquals(expected:Long,actual:Long,tolerance:Long) {
        assertTrue("expected $expected ± $tolerance, got $actual",abs(expected-actual)<=tolerance)
    }
}
