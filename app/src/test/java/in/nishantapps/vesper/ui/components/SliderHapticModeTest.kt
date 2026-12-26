package `in`.nishantapps.vesper.ui.components

import org.junit.Assert.*
import org.junit.Test

class SliderHapticModeTest {
    @Test fun defaultsAndStoredModes() {
        assertEquals(SliderHapticMode.SYSTEM,SliderHapticMode.fromStored(null))
        assertEquals(SliderHapticMode.SYSTEM,SliderHapticMode.fromStored("unknown"))
        SliderHapticMode.entries.forEach { assertEquals(it,SliderHapticMode.fromStored(it.stored)) }
    }

    @Test fun motorPulsesAreShortAndStrongIsDistinct() {
        val subtle=SliderHapticMode.SUBTLE
        val strong=SliderHapticMode.STRONG
        assertTrue(subtle.durationMs in 1L..44L)
        assertTrue(strong.durationMs in 1L..44L)
        assertTrue(subtle.durationMs<strong.durationMs)
        assertTrue(subtle.amplitude in 1..255)
        assertTrue(strong.amplitude in 1..255)
        assertTrue(subtle.amplitude<strong.amplitude)
        assertEquals(0L,SliderHapticMode.OFF.durationMs)
        assertEquals(0L,SliderHapticMode.SYSTEM.durationMs)
    }
}
