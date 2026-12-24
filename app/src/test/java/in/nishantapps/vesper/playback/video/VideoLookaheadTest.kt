package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test

class VideoLookaheadTest {
    @Test fun earlyAttemptAndNearEndRefreshOnly() {
        assertTrue(shouldBufferNextVideo(180_000L,false,0))
        assertFalse(shouldBufferNextVideo(120_000L,true,80_000L))
        assertFalse(shouldBufferNextVideo(35_000L,true,2_000L))
        assertTrue(shouldBufferNextVideo(35_000L,true,60_000L))
    }

    @Test fun promotionRequiresFreshReadyBufferAtTheMappedPosition() {
        assertTrue(canPromoteNextVideo(1_000L,true,12_000L,11_000L,16_000L))
        assertFalse(canPromoteNextVideo(60_000L,true,12_000L,11_000L,16_000L))
        assertFalse(canPromoteNextVideo(1_000L,false,12_000L,11_000L,16_000L))
        assertFalse(canPromoteNextVideo(1_000L,true,1_000L,11_000L,16_000L))
        assertFalse(canPromoteNextVideo(1_000L,true,16_000L,11_000L,16_000L))
    }
}
