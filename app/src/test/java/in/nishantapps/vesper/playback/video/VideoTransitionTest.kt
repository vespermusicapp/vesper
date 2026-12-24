package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test

class VideoTransitionTest {
    @Test fun bufferingOrMissingFrameKeepsArtworkVisible() {
        assertFalse(videoRevealTarget(false,true,true))
        assertFalse(videoRevealTarget(true,false,true))
        assertFalse(videoRevealTarget(true,true,false))
        assertTrue(videoRevealTarget(true,true,true))
    }

    @Test fun retainedTextureOutlivesReverseAnimation() {
        assertTrue(VIDEO_RETIRE_MS>VIDEO_REVEAL_MS)
        assertTrue(VIDEO_FIRST_FRAME_WAIT_MS in 500L..2_000L)
    }
}
