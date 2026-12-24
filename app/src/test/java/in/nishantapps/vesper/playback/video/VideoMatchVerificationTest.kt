package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test

class VideoMatchVerificationTest {
    @Test fun twoIndependentAnchorsVerifyEditedVideo() {
        val match=verifiedVideoAlignment(listOf(
            FingerprintAnchor(10_000,22_000,.94), FingerprintAnchor(100_000,120_000,.92)),
            180_000,203_000)
        assertNotNull(match)
        assertEquals(22_000L,match!!.audioToVideo(10_000))
        assertEquals(100_000L,match.videoToAudio(120_000))
    }

    @Test fun aSingleChorusCannotVerifyRecording() {
        val a=FingerprintAnchor(20_000,29_000,.99)
        assertNull(verifiedVideoAlignment(listOf(a),180_000,189_000))
        assertNull(verifiedVideoAlignment(listOf(a,FingerprintAnchor(22_000,31_000,.99)),180_000,189_000))
    }

    @Test fun rejectsWeakReversedAndOutOfBoundsEvidence() {
        val a=FingerprintAnchor(20_000,29_000,.94)
        for(b in listOf(FingerprintAnchor(80_000,90_000,.79),FingerprintAnchor(80_000,12_000,.99),
            FingerprintAnchor(181_000,190_000,.99),FingerprintAnchor(80_000,180_000,.99))) {
            assertNull(verifiedVideoAlignment(listOf(a,b),180_000,189_000))
        }
    }

    @Test fun verificationWindowMovesAwayFromFirstLandmark() {
        assertTrue(verificationWindowStart(180_000,5_000,7_000)>100_000)
        assertTrue(verificationWindowStart(180_000,170_000,7_000)<50_000)
        assertTrue(kotlin.math.abs(verificationWindowStart(30_000,15_000,6_000)+3_000-15_000)>=12_000)
    }
}
