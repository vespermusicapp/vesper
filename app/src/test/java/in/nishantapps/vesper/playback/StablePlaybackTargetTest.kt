package `in`.nishantapps.vesper.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class StablePlaybackTargetTest {
    @Test fun briefBandwidthSpikesDoNotRestartPreloading() {
        val policy=StablePlaybackTarget<String,Int>(3_000)
        assertEquals(5_000,policy.update("track",5_000,0))
        assertEquals(5_000,policy.update("track",0,1_000))
        assertEquals(5_000,policy.update("track",10_000,2_000))
        assertEquals(5_000,policy.update("track",5_000,3_000))
        assertEquals(5_000,policy.update("track",0,4_000))
        assertEquals(0,policy.update("track",0,7_000))
    }
    @Test fun saverAndNewTrackApplyWithoutDelay() {
        val policy=StablePlaybackTarget<String,Int>()
        assertEquals(10_000,policy.update("a",10_000,0))
        assertEquals(0,policy.update("a",0,100,immediate=true))
        assertEquals(5_000,policy.update("b",5_000,200))
        policy.reset()
        assertEquals(10_000,policy.update("b",10_000,201))
    }
    @Test fun staleClockDoesNotSkipDwell() {
        val policy=StablePlaybackTarget<String,Int>()
        assertEquals(1,policy.update("a",1,10_000))
        assertEquals(1,policy.update("a",2,11_000))
        assertEquals(1,policy.update("a",2,10_500))
        assertEquals(2,policy.update("a",2,13_500))
    }
}
