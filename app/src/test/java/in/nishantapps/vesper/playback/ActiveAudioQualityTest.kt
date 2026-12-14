package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test

class ActiveAudioQualityTest {
    @Test fun monochromeRequiresFlac() {
        val source=PreparedAudioSource(PlaybackOrigin.MONOCHROME)
        assertEquals("FLAC · 44.1 kHz",activeAudioFormat("song",source,"audio/flac",-1,44100)?.badge)
        assertNull(activeAudioFormat("song",source,"audio/opus",128000,48000))
    }

    @Test fun opusUsesSelectedBitrateBeforeResolverEstimate() {
        val source=PreparedAudioSource(PlaybackOrigin.YOUTUBE,160)
        val format=activeAudioFormat("song",source,"audio/opus",128000,48000)
        assertEquals("Opus · 48 kHz",format?.badge)
        assertEquals(128,format?.bitrateKbps)
        assertEquals(48000,format?.sampleRateHz)
        assertEquals(160,activeAudioFormat("song",source,"audio/opus",-1,48000)?.bitrateKbps)
    }

    @Test fun sampleRateIsDynamicAndUnknownIsNotInvented() {
        val source=PreparedAudioSource(PlaybackOrigin.MONOCHROME)
        assertEquals("FLAC · 96 kHz",activeAudioFormat("song",source,"audio/flac",-1,96000)?.badge)
        assertEquals("FLAC",activeAudioFormat("song",source,"audio/flac",-1,-1)?.badge)
    }

    @Test fun unknownBitrateIsNotInventedAndAacIsNotCalledOpus() {
        val source=PreparedAudioSource(PlaybackOrigin.YOUTUBE)
        assertEquals("Opus",activeAudioFormat("song",source,"audio/opus",-1,-1)?.badge)
        assertEquals("AAC · 44.1 kHz",activeAudioFormat("song",source,"audio/mp4a-latm",128000,44100)?.badge)
        assertNull(activeAudioFormat("song",source,null,-1,-1))
    }
}
