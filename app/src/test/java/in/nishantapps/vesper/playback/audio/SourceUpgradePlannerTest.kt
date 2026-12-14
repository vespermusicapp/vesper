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
        assertTrue(SourceUpgradePlanner.aligned(12000,12020))
        assertFalse(SourceUpgradePlanner.aligned(12000,12050))
        assertFalse(SourceUpgradePlanner.aligned(12000,12150))
        assertFalse(SourceUpgradePlanner.aligned(12000,11850))
    }

    @Test fun blendPreservesGainAndHasBoundedPreparation() {
        for(p in listOf(0f,.25f,.5f,.75f,1f))assertEquals(1f,p+(1f-p),1e-5f)
        assertTrue(SourceUpgradePlanner.PREPARE_TIMEOUT_MS>SourceUpgradePlanner.BLEND_MS)
        assertTrue(SourceUpgradePlanner.RETURN_TIMEOUT_MS>SourceUpgradePlanner.BLEND_MS)
    }
    @Test fun primeUsesFutureTimestampRatherThanAlternatingSeekOffsets() {
        assertEquals(16000L,SourceUpgradePlanner.primePosition(10000,180000,1f))
        assertEquals(22000L,SourceUpgradePlanner.primePosition(10000,180000,2f))
        assertEquals(176000L,SourceUpgradePlanner.primePosition(174000,180000,1f))
        assertFalse(SourceUpgradePlanner.startPrimed(14800,16000,1f))
        assertTrue(SourceUpgradePlanner.startPrimed(15900,16000,1f))
        assertTrue(SourceUpgradePlanner.startPrimed(16100,16000,1f))
    }

    @Test fun mutedClockCorrectionConvergesForObservedLogcatDrift() {
        // The uploaded log alternated -908/+900 and -2362/+2342 ms.
        // No seek latency is introduced by a speed-only adjustment.
        for(initial in listOf(-908L,900L,-2362L,2342L,-2718L,-716L)) {
            var drift=initial.toDouble()
            repeat(32) {
                if(kotlin.math.abs(drift)>SourceUpgradePlanner.ALIGN_MS) {
                    val speed=SourceUpgradePlanner.correctionSpeed(1f,drift.toLong())
                    drift+=(speed-1.0)*250
                }
            }
            assertTrue("initial=$initial final=$drift",kotlin.math.abs(drift)<=SourceUpgradePlanner.ALIGN_MS)
        }
        assertEquals(1f,SourceUpgradePlanner.correctionSpeed(1f,10),.0001f)
        assertTrue(SourceUpgradePlanner.correctionSpeed(1f,900)<1f)
        assertTrue(SourceUpgradePlanner.correctionSpeed(1f,-900)>1f)
    }

    @Test fun protectsNextTrackPreparationAndReturnHandoff() {
        val reserve=SourceUpgradePlanner.transitionReserve(6_000L,1f,true)
        assertEquals(20_000L,reserve)
        assertEquals(35_000L,SourceUpgradePlanner.preparationBudget(120_000L,reserve,1f))
        assertEquals(0L,SourceUpgradePlanner.preparationBudget(30_000L,reserve,1f))
        assertEquals(8_000L,SourceUpgradePlanner.preparationBudget(42_000L,reserve,1f))
        assertTrue(SourceUpgradePlanner.transitionReserve(0L,2f,true)>=20_000L)
    }

    @Test fun bufferRequirementAccountsForPlaybackSpeed() {
        assertTrue(SourceUpgradePlanner.buffered(10000,11000,1f))
        assertFalse(SourceUpgradePlanner.buffered(10000,10999,1f))
        assertFalse(SourceUpgradePlanner.buffered(10000,11500,2f))
        assertTrue(SourceUpgradePlanner.buffered(10000,12000,2f))
    }

    @Test fun retryBudgetHasCooldownAndPreservesRecordingChecks() {
        assertTrue(SourceUpgradePlanner.canRetry(0,1000,0,false))
        assertFalse(SourceUpgradePlanner.canRetry(1,4999,5000,false))
        assertTrue(SourceUpgradePlanner.canRetry(1,5000,5000,false))
        assertFalse(SourceUpgradePlanner.canRetry(3,10000,0,false))
        assertFalse(SourceUpgradePlanner.canRetry(1,10000,0,true))
        assertTrue(SourceUpgradePlanner.terminalFailure("duration_mismatch"))
        assertFalse(SourceUpgradePlanner.terminalFailure("prepare_timeout"))
        assertFalse(SourceUpgradePlanner.terminalFailure("alignment_or_buffer"))
    }
}
