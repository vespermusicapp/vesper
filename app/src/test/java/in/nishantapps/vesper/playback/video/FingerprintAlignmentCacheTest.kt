package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test

class FingerprintAlignmentCacheTest {
    private val key=fingerprintCacheKey("scope","track","yt://reference","SMALL","100000","video","103000")
    private val map=AudioVideoAlignment(listOf(FingerprintAnchor(5_000,8_000,.92),
        FingerprintAnchor(45_000,48_000,.95),FingerprintAnchor(80_000,83_000,.91)))

    @Test fun persistsOnlyVerifiedTimestampAnchorsAndRestoresTheMap() {
        val encoded=encodeFingerprintCache(mapOf(key to map))
        assertFalse(encoded.contains("yt://reference"))
        assertFalse(encoded.contains("scope"))
        val restored=decodeFingerprintCache(encoded).getValue(key)
        assertEquals(map.anchors,restored.anchors)
        assertEquals(53_000L,restored.audioToVideo(50_000L))
        assertEquals(50_000L,restored.videoToAudio(53_000L))
    }
    @Test fun identityDigestIsStableAndSeparatesSourceVersionsAndAccounts() {
        assertEquals(key,fingerprintCacheKey("scope","track","yt://reference","SMALL","100000","video","103000"))
        assertNotEquals(key,fingerprintCacheKey("scope2","track","yt://reference","SMALL","100000","video","103000"))
        assertNotEquals(key,fingerprintCacheKey("scope","track","yt://reference","LOSSLESS","100000","video","103000"))
        assertNotEquals(key,fingerprintCacheKey("scope","track","yt://reference","SMALL","100000","video","104000"))
        assertNotEquals(fingerprintCacheKey("ab","c"),fingerprintCacheKey("a","bc"))
    }
    @Test fun corruptedOrNonMonotoneAnchorsAreNotTrusted() {
        assertTrue(decodeFingerprintCache("$key;100,200,NaN").isEmpty())
        assertTrue(decodeFingerprintCache("$key;100,200,0.3").isEmpty())
        assertTrue(decodeFingerprintCache("$key;100,200,0.9|300,100,0.9").isEmpty())
        assertTrue(decodeFingerprintCache("bad;100,200,0.9").isEmpty())
        assertTrue(decodeFingerprintCache("$key;100,200,0.9|broken").isEmpty())
    }
    @Test fun skipsAProbeOnlyWhenTheRequestedRegionAlreadyHasAnAnchor() {
        assertFalse(needsFingerprintLandmark(map,40_000,18_000))
        assertTrue(needsFingerprintLandmark(map,20_000,10_000))
        assertTrue(needsFingerprintLandmark(null,40_000,18_000))
    }
    @Test fun boundedCacheRetainsMostRecentRecords() {
        val entries=(0..179).associate{fingerprintCacheKey(it.toString()) to map}
        val restored=decodeFingerprintCache(encodeFingerprintCache(entries))
        assertEquals(160,restored.size)
        assertFalse(restored.containsKey(fingerprintCacheKey("0")))
        assertTrue(restored.containsKey(fingerprintCacheKey("179")))
    }
}
