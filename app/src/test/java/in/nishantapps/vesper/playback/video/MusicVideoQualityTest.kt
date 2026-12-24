package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test

class MusicVideoQualityTest {
    @Test fun defaultTargetsFullHdInBothOrientations() {
        val policy=MusicVideoQuality.forPlayback(false)
        assertEquals(1920,policy.maxDimension)
        assertTrue(policy.preferHighest)
        assertEquals(1280,policy.startupMaxDimension)
        assertFalse(policy.forceHighestAfterStartup(4_000_000L))
        assertTrue(policy.forceHighestAfterStartup(15_000_000L))
        assertTrue(policy.initialBandwidth>=8_000_000L)
        assertTrue(policy.bufferingGraceMs>0)
    }
    @Test fun dataSaverRemainsAdaptiveAndLowerResolution() {
        val policy=MusicVideoQuality.forPlayback(true)
        assertEquals(854,policy.maxDimension)
        assertFalse(policy.preferHighest)
        assertEquals(policy.maxDimension,policy.startupMaxDimension)
        assertFalse(policy.forceHighestAfterStartup(50_000_000L))
        assertTrue(policy.initialBandwidth<MusicVideoQuality.HD.initialBandwidth)
    }
    @Test fun startupPositionPreloadsAheadOnlyDuringPlayback() {
        assertEquals(10_600L,videoStartupPosition(VideoPlaybackHandoff(10_000L,true),180_000L,1f))
        assertEquals(10_000L,videoStartupPosition(VideoPlaybackHandoff(10_000L,false),180_000L,1f))
        assertEquals(179_999L,videoStartupPosition(VideoPlaybackHandoff(179_990L,true),180_000L,2f))
    }
}
