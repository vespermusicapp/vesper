package `in`.nishantapps.vesper.ui.player

import org.junit.Assert.*
import org.junit.Test

class MusicVideoCropTest {
    @Test fun matchingAspectDoesNotZoom() {
        val (x,y)=videoCropScale(16f/9f,1920,1080)
        assertEquals(1f,x,.001f)
        assertEquals(1f,y,.001f)
    }
    @Test fun ultrawidePhoneFillsAllCornersByCroppingVerticalEdges() {
        val (x,y)=videoCropScale(16f/9f,2400,1080)
        assertEquals(1f,x,.001f)
        assertEquals(1.25f,y,.001f)
        assertEquals(16f/9f,(2400f*x)/(1080f*y),.001f)
    }
    @Test fun wideSourceInNarrowerViewportCropsSidesWithoutStretching() {
        val (x,y)=videoCropScale(2.4f,1600,900)
        assertEquals(1.35f,x,.001f)
        assertEquals(1f,y,.001f)
        assertEquals(2.4f,(1600f*x)/(900f*y),.001f)
    }
    @Test fun invalidDimensionsAndAspectPreserveIdentity() {
        assertEquals(1f to 1f,videoCropScale(0f,1920,1080))
        assertEquals(1f to 1f,videoCropScale(Float.NaN,1920,1080))
        assertEquals(1f to 1f,videoCropScale(16f/9f,0,1080))
    }
}
