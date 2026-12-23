package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoLyricCenterTest {
    @Test fun centersMeasuredLineIncludingViewportPadding() {
        assertEquals(133f,videoLyricCenterDelta(200,50,-100,300),.01f)
    }
    @Test fun alreadyCenteredLineDoesNotScroll() {
        assertEquals(0f,videoLyricCenterDelta(67,50,-100,300),.01f)
    }
    @Test fun tallLyricAnchorsAtViewportStartInsteadOfClippingBothEnds() {
        assertEquals(20f,videoLyricCenterDelta(-40,500,-60,340),.01f)
    }
    @Test fun unmeasuredViewportDoesNotScroll() {
        assertEquals(0f,videoLyricCenterDelta(70,40,0,0),.01f)
    }
}
