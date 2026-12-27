package `in`.nishantapps.vesper.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastRangeTest {
    @Test fun fullFile() = assertEquals(AudioRange(0, 999), castRange(null, 1000))
    @Test fun partialFile() = assertEquals(AudioRange(10, 29), castRange("bytes=10-29", 1000))
    @Test fun remainingFile() = assertEquals(AudioRange(500, 999), castRange("bytes=500-", 1000))
    @Test fun suffix() = assertEquals(AudioRange(900, 999), castRange("bytes=-100", 1000))
    @Test fun clampEnd() = assertEquals(AudioRange(900, 999), castRange("bytes=900-1200", 1000))
    @Test fun invalidRanges() {
        listOf("bytes=1000-", "bytes=30-10", "bytes=0-1,3-4", "bytes=-0", "bytes=-", "bad").forEach {
            assertNull(castRange(it, 1000))
        }
    }
}
