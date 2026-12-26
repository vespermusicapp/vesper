package `in`.nishantapps.vesper.ui.components

import org.junit.Assert.*
import org.junit.Test

class SliderHapticGateTest {
    @Test fun continuousTicksOnlyAtDetents() {
        val gate=SliderHapticGate()
        assertFalse(gate.shouldTick(0f,.01f,0f..1f,0,0))
        assertTrue(gate.shouldTick(.01f,.04f,0f..1f,0,50))
        assertFalse(gate.shouldTick(.04f,.05f,0f..1f,0,100))
        assertTrue(gate.shouldTick(.05f,.10f,0f..1f,0,150))
    }

    @Test fun discreteStepsAndRateLimit() {
        val gate=SliderHapticGate()
        assertTrue(gate.shouldTick(5f,10f,5f..60f,10,0))
        assertFalse(gate.shouldTick(10f,15f,5f..60f,10,10))
        assertTrue(gate.shouldTick(15f,20f,5f..60f,10,50))
        assertFalse(gate.shouldTick(20f,20f,5f..60f,10,100))
        assertTrue(gate.shouldTick(20f,15f,5f..60f,10,150))
    }

    @Test fun repeatedCallbacksAndInvalidRangesAreSilent() {
        val gate=SliderHapticGate()
        assertTrue(gate.shouldTick(0f,.5f,0f..1f,0,0))
        assertFalse(gate.shouldTick(0f,.5f,0f..1f,0,100))
        assertFalse(gate.shouldTick(0f,.5f,0f..1f,0,200))
        assertTrue(gate.shouldTick(0f,.5f,0f..1f,0,500))
        assertFalse(gate.shouldTick(0f,1f,0f..0f,0,600))
        assertFalse(gate.shouldTick(0f,Float.NaN,0f..1f,0,700))
    }
}
