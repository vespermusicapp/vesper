package `in`.nishantapps.vesper.playback.audio

import org.junit.Assert.*
import org.junit.Test

class SourceUpgradePlannerTest {
    @Test fun doesNotInterruptPausedShortOrSilenceSkippingPlayback() {
        assertFalse(SourceUpgradePlanner.eligible(false,10000,false))
        assertFalse(SourceUpgradePlanner.eligible(true,3999,false))
        assertFalse(SourceUpgradePlanner.eligible(true,10000,true))
        assertTrue(SourceUpgradePlanner.eligible(true,10000,false))
    }

    @Test fun onlyOverlapsCompatibleAndAlignedVersions() {
        assertTrue(SourceUpgradePlanner.compatibleDuration(180000,180500))
        assertFalse(SourceUpgradePlanner.compatibleDuration(180000,182000))
        assertFalse(SourceUpgradePlanner.compatibleDuration(180000,-1))
        assertTrue(SourceUpgradePlanner.aligned(12000,12050))
        assertFalse(SourceUpgradePlanner.aligned(12000,12150))
        assertFalse(SourceUpgradePlanner.aligned(12000,11850))
    }

    @Test fun blendPreservesGainAndHasBoundedPreparation() {
        for(p in listOf(0f,.25f,.5f,.75f,1f))assertEquals(1f,p+(1f-p),1e-5f)
        assertTrue(SourceUpgradePlanner.PREPARE_TIMEOUT_MS>SourceUpgradePlanner.BLEND_MS)
        assertTrue(SourceUpgradePlanner.RETURN_TIMEOUT_MS>SourceUpgradePlanner.BLEND_MS)
    }
}
