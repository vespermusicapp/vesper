package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test

class MusicVideoQualityTest {
    @Test fun defaultTargetsFullHdInBothOrientations() {
        val policy=MusicVideoQuality.forPlayback(false)
        assertEquals(1920,policy.maxDimension)
        assertTrue(policy.preferHighest)
        assertTrue(policy.initialBandwidth>=8_000_000L)
        assertTrue(policy.bufferingGraceMs>0)
    }
    @Test fun dataSaverRemainsAdaptiveAndLowerResolution() {
        val policy=MusicVideoQuality.forPlayback(true)
        assertEquals(854,policy.maxDimension)
        assertFalse(policy.preferHighest)
        assertTrue(policy.initialBandwidth<MusicVideoQuality.HD.initialBandwidth)
    }
}
