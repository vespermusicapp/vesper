package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test

class NetworkBufferPolicyTest {
    private val p=NetworkBufferPolicy
    private val now=100_000L
    private val remote=BufferMedia(true,256_000)
    private fun network(bps:Long?=null,metered:Boolean=false)=BufferNetwork(true,true,metered,bps,now)
    @Test fun validatedFastRouteRetainsQuickStartup() {
        assertEquals(BufferConnection.FAST,p.connection(network(10_000_000),256_000,1f,now))
        assertEquals(p.primaryBaseline.copy(startMs=4_000,resumeMs=4_000),
            p.profile(network(10_000_000),remote,1f,now))
    }
    @Test fun slowRoutePrioritizesRecoveryInsteadOfPreload() {
        val profile=p.profile(network(300_000),remote,1f,now)
        assertEquals(BufferConnection.CONSTRAINED,p.connection(network(300_000),256_000,1f,now))
        assertEquals(30_000,profile.minMs)
        assertEquals(60_000,profile.maxMs)
        assertEquals(5_000,profile.resumeMs)
        assertEquals(0,profile.preloadMs)
    }
    @Test fun meteredRouteCapsSpeculativePreloadEvenWhenFast() {
        assertEquals(2_000,p.profile(network(20_000_000,true),remote,1f,now).preloadMs)
        assertEquals(5_000,p.profile(network(),remote,1f,now).preloadMs)
    }
    @Test fun expiredOrMissingSamplesDoNotPretendToMeasureBandwidth() {
        assertEquals(BufferConnection.BALANCED,p.connection(network(300_000),256_000,1f,now+60_001))
        assertEquals(BufferConnection.BALANCED,p.connection(network(),null,1f,now))
        assertEquals(BufferConnection.BALANCED,p.connection(network(100_000_000),256_000,1f,now-1))
    }
    @Test fun bitrateAndPlaybackSpeedAffectHeadroom() {
        val n=network(2_500_000)
        assertEquals(BufferConnection.FAST,p.connection(n,256_000,1f,now))
        assertEquals(BufferConnection.CONSTRAINED,p.connection(n,2_000_000,1f,now))
        assertEquals(BufferConnection.CONSTRAINED,p.connection(n,1_000_000,2f,now))
    }
    @Test fun localLiveAndDisabledKeepBaseline() {
        val offline=BufferNetwork(connected=false)
        assertEquals(p.primaryBaseline,p.profile(offline,BufferMedia(false),1f,now))
        assertEquals(p.primaryBaseline,p.profile(offline,remote.copy(live=true),1f,now))
        assertEquals(p.primaryBaseline,p.profile(offline,remote,1f,now,enabled=false))
        assertEquals(0,p.profile(offline,remote,1f,now).preloadMs)
        assertEquals(1_000,p.profile(offline,remote,1f,now).startMs)
        assertEquals(0,p.profile(network(300_000),remote,1f,now,secondary=true).preloadMs)
    }
    @Test fun bufferHysteresisDoesNotOscillateBetweenThresholds() {
        val profile=p.profile(network(300_000),remote,1f,now)
        fun load(ms:Long,was:Boolean,bytes:Int=0)=p.continueLoading(profile,ms*1000,1f,was,bytes,16*1024*1024)
        assertTrue(load(29_999,false))
        assertTrue(load(45_000,true))
        assertFalse(load(45_000,false))
        assertFalse(load(60_000,true))
        assertTrue(load(1_000,true,20*1024*1024))
        assertFalse(load(10_000,true,20*1024*1024))
    }
    @Test fun startupAndRecoveryThresholdsUsePlayoutTime() {
        val profile=p.profile(network(300_000),remote,1f,now)
        assertFalse(p.start(profile,3_999_000,1f,false))
        assertTrue(p.start(profile,4_000_000,1f,false))
        assertFalse(p.start(profile,4_000_000,1f,true))
        assertFalse(p.start(profile,5_000_000,2f,true))
        assertTrue(p.start(profile,10_000_000,2f,true))
    }
    @Test fun remotePrimaryBuffersTwoNominalPartsAcrossOnlineProfiles() {
        for(n in listOf(network(100_000),network(),network(10_000_000))) {
            val profile=p.profile(n,remote,1f,now)
            assertTrue(profile.startMs>=4_000)
            assertTrue(profile.resumeMs>=4_000)
            assertFalse(p.start(profile,7_999_000,2f,false))
            assertTrue(p.start(profile,8_000_000,2f,false))
        }
        assertEquals(750,p.profile(network(10_000_000),remote,1f,now,secondary=true).startMs)
    }
    @Test fun recoverySmoothingIsAsymmetric() {
        assertEquals(500_000L,p.smooth(8_000_000,500_000))
        assertEquals(2_375_000L,p.smooth(500_000,8_000_000))
    }
}
