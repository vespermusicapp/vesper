package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test

class FlacRangeReuseTest {
    private val now=100_000L
    private val headers=mapOf("ETag" to listOf("\"fixture-v1\""),"Cache-Control" to listOf("private, max-age=120"),
        "Content-Range" to listOf("bytes 0-41/1000"))
    @Test fun strongVersionAndExactRangeRequired() {
        val probe=flacReuseProof(headers,"resource",false,0,42,now)!!
        val full=flacReuseProof(headers-"Content-Range","resource",true,0,1000,now)!!
        assertTrue(probe.matches(full,now))
        assertEquals(now+60_000,probe.freshUntil)
        assertFalse(probe.matches(flacReuseProof(headers,"another",false,0,42,now),now))
        assertFalse(probe.matches(flacReuseProof(headers+("ETag" to listOf("\"fixture-v2\"")),"resource",false,0,42,now),now))
        assertFalse(probe.matches(full,now+60_000))
        assertNull(flacReuseProof(headers,"resource",false,1,42,now))
        assertNull(flacReuseProof(headers,"resource",false,0,41,now))
        assertNull(flacReuseProof(headers-"ETag","resource",false,0,42,now))
        assertNull(flacReuseProof(headers+("ETag" to listOf("W/\"fixture-v1\"")),"resource",false,0,42,now))
    }
    @Test fun noStoreUnknownFreshnessAndAmbiguousHeadersBypass() {
        for(h in listOf(headers-"Cache-Control",headers+("Cache-Control" to listOf("no-store")),
            headers+("Cache-Control" to listOf("max-age=0")),headers+("Vary" to listOf("Accept-Encoding")),
            headers+("Content-Encoding" to listOf("gzip")),headers+("Content-Range" to listOf("bytes 0-41/1000","bytes 0-41/2000"))))
            assertNull(flacReuseProof(h,"resource",false,0,42,now))
    }
    @Test fun rangeWindowHandlesOffsetsLruExpiryAndNamespaces() {
        val memory=FlacRangeMemory(8,4)
        val proof=FlacReuseProof("version",100,now+1000)
        val data=byteArrayOf(0,1,2,3,4,5,6,7)
        val out=ByteArray(8)
        memory.selectNamespace("a")
        memory.put("a",proof,10,data,0,4,now)
        memory.put("a",proof,14,data,4,4,now)
        assertEquals(3,memory.read("a",proof,11,out,0,8,now))
        assertArrayEquals(byteArrayOf(1,2,3),out.copyOf(3))
        memory.put("a",proof,20,data,0,4,now)
        assertEquals(8,memory.size(now))
        assertEquals(0,memory.read("a",proof,14,out,0,4,now))
        assertEquals(0,memory.read("a",proof.copy(representation="other"),10,out,0,4,now))
        memory.selectNamespace("b")
        assertEquals(0,memory.size(now))
        memory.put("a",proof,10,data,0,4,now)
        assertEquals(0,memory.size(now))
        memory.put("b",proof,10,data,0,4,now)
        assertEquals(0,memory.size(now+1000))
    }
}
