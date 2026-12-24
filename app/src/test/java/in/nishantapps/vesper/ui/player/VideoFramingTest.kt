package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.*
import org.junit.Test

class VideoFramingTest {
    private val wide=videoViewport(16f/9f,2400f,1080f)
    @Test fun fitShowsEverythingAndFillRemovesGaps() {
        assertEquals(1920f,wide.fitWidth,.01f)
        assertEquals(1080f,wide.fitHeight,.01f)
        assertTrue(wide.hasGap(VideoFraming()))
        assertEquals(1.25f,wide.fillZoom,.001f)
        assertFalse(wide.hasGap(VideoFraming(wide.fillZoom)))
        assertEquals(VideoFraming(),wide.fitOrFill(VideoFraming(wide.fillZoom)))
    }
    @Test fun portraitFitsWithoutDistortion() {
        val portrait=videoViewport(9f/16f,2400f,1080f)
        assertEquals(607.5f,portrait.fitWidth,.01f)
        assertEquals(1080f,portrait.fitHeight,.01f)
        assertTrue(portrait.hasGap(VideoFraming()))
        assertFalse(portrait.hasGap(VideoFraming(portrait.fillZoom)))
        assertTrue(portrait.maxZoom>=portrait.fillZoom)
    }
    @Test fun panningNeverExposesNewGapsAndFitResetsPan() {
        val p=wide.clamp(VideoFraming(1.25f,2f,2f))
        assertEquals(0f,p.panX,.001f)
        assertEquals(.125f,p.panY,.001f)
        assertEquals(VideoFraming(),wide.clamp(VideoFraming(.5f,2f,2f)))
    }
    @Test fun pinchKeepsThePointBelowTheFingersAnchored() {
        val first=VideoFraming(1.5f)
        val next=wide.gesture(first,1.5f,1400f,640f,0f,0f)
        assertEquals(2.25f,next.zoom,.001f)
        assertEquals(-100f/2400f,next.panX,.001f)
        assertEquals(-50f/1080f,next.panY,.001f)
    }
    @Test fun noGapForNativeAspectAtFitAndInvalidInputIsSafe() {
        assertFalse(videoViewport(16f/9f,1920f,1080f).hasGap(VideoFraming()))
        assertEquals(1f,videoViewport(Float.NaN,0f,0f).fillZoom,.001f)
    }
    @Test fun ambientUsesActualQuadrantsAndIgnoresMissingFrames() {
        val red=0xffff0000.toInt();val green=0xff00ff00.toInt()
        val blue=0xff0000ff.toInt();val white=0xffffffff.toInt()
        assertEquals(VideoAmbientColors(red,green,blue,white),videoAmbientColors(intArrayOf(red,green,blue,white),2,2))
        assertNull(videoAmbientColors(IntArray(4),2,2))
    }
}
