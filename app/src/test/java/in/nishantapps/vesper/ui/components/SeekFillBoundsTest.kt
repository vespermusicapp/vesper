package `in`.nishantapps.vesper.ui.components

import org.junit.Assert.*
import org.junit.Test

class SeekFillBoundsTest {
    @Test fun centeredControlsFillOnlyAwayFromNeutral() {
        assertEquals(.5f to .5f,seekFillBounds(.5f,.5f))
        assertEquals(.25f to .5f,seekFillBounds(.25f,.5f))
        assertEquals(.5f to .75f,seekFillBounds(.75f,.5f))
        assertEquals(0f to .5f,seekFillBounds(0f,.5f))
        assertEquals(.5f to 1f,seekFillBounds(1f,.5f))
    }

    @Test fun directionMirrorsForRtl() {
        assertEquals(.5f to .75f,seekFillBounds(.25f,.5f,true))
        assertEquals(.25f to .5f,seekFillBounds(.75f,.5f,true))
        assertEquals(.5f to .5f,seekFillBounds(.5f,.5f,true))
    }

    @Test fun regularSeekBarsRetainStartBasedFill() {
        assertEquals(0f to .25f,seekFillBounds(.25f))
        assertEquals(.75f to 1f,seekFillBounds(.25f,rtl=true))
        assertEquals(0f to 0f,seekFillBounds(0f))
    }
}
