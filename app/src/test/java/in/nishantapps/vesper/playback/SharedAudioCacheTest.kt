package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test

class SharedAudioCacheTest {
    private val id="abcdefghijk"
    private val stream=RemoteAudioStream(
        "https://rr1.googlevideo.com/videoplayback?lmt=123456789&expire=123&sig=private",120,
        contentLength=4000000,itag=251,reportedAudioMime="audio/webm; codecs=opus"
    )
    @Test fun signatureRotationDoesNotChangeRepresentationKey() {
        val key=sharedAudioIdentity(id,stream)
        assertNotNull(key)
        assertEquals(key,sharedAudioIdentity(id,stream.copy(url="https://rr2.googlevideo.com/videoplayback?lmt=123456789&sig=different&expire=456")))
        assertTrue(key!!.matches(Regex("[0-9a-f]{64}")))
        assertFalse(key.contains("private"))
    }
    @Test fun differentTrackFormatLengthOrRevisionNeverCollide() {
        val key=sharedAudioIdentity(id,stream)
        listOf(stream.copy(itag=140),stream.copy(contentLength=4000001),stream.copy(reportedAudioMime="audio/mp4; codecs=mp4a"),
            stream.copy(url=stream.url.replace("123456789","123456790"))).forEach{assertNotEquals(key,sharedAudioIdentity(id,it))}
        assertNotEquals(key,sharedAudioIdentity("12345678901",stream))
    }
    @Test fun unversionedOrNonProgressiveSourcesAreNotCached() {
        listOf(stream.copy(url="https://rr1.googlevideo.com/videoplayback?sig=private"),
            stream.copy(url="https://example.com/videoplayback?lmt=123"),
            stream.copy(url=stream.url+"&lmt=12"),
            stream.copy(contentLength=null),stream.copy(itag=null),
            stream.copy(reportedAudioMime="video/mp4"),
            stream.copy(transport=AudioTransport.HLS),stream.copy(transport=AudioTransport.SABR),
            stream.copy(transport=AudioTransport.RANGED)).forEach{assertNull(sharedAudioIdentity(id,it))}
        assertNull(sharedAudioIdentity("bad",stream))
    }
    @Test fun respectsExplicitNonCacheableResponses() {
        assertTrue(cacheableAudioResponse(mapOf("Cache-Control" to listOf("private, max-age=3600"))))
        assertFalse(cacheableAudioResponse(mapOf("cache-control" to listOf("private, NO-STORE"))))
        assertFalse(cacheableAudioResponse(mapOf("Cache-Control" to listOf("no-cache"))))
        assertFalse(cacheableAudioResponse(mapOf("Cache-Control" to listOf("max-age=0"))))
        assertFalse(cacheableAudioResponse(mapOf("Pragma" to listOf("no-cache"))))
        assertFalse(cacheableAudioResponse(mapOf("Vary" to listOf("*"))))
        assertFalse(cacheableAudioResponse(mapOf("Content-Encoding" to listOf("gzip"))))
    }
    @Test fun cacheIsOptInAndFreshnessMustBeExplicit() {
        assertEquals(0,DEFAULT_AUDIO_CACHE_LIMIT_MB)
        assertEquals(0L,audioCacheFreshSeconds(emptyMap()))
        assertEquals(900L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=3600"))))
        assertEquals(20L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60"),"Age" to listOf("40"))))
        assertEquals(0L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60"),"Age" to listOf("60"))))
        assertEquals(0L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60, max-age=120"))))
        assertEquals(0L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60"),"Age" to listOf("invalid"))))
        assertEquals(0L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60"),"Vary" to listOf("Accept-Encoding"))))
        assertEquals(0L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60, no-store"))))
    }
    @Test fun dateAndAgeBothLimitFreshness() {
        val date="Wed, 16 Dec 2026 08:00:00 GMT"
        val now=java.time.Instant.parse("2026-12-16T08:00:30Z").toEpochMilli()
        assertEquals(30L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60"),
            "Date" to listOf(date),"Age" to listOf("10")),now))
        assertEquals(10L,audioCacheFreshSeconds(mapOf("Cache-Control" to listOf("max-age=60"),
            "Date" to listOf(date),"Age" to listOf("50")),now))
        assertFalse(audioCacheFresh(now,now))
        assertTrue(audioCacheFresh(now+1000,now))
        assertFalse(audioCacheFresh(now+900001,now))
        assertFalse(audioCacheFresh(-1,now))
    }
    @Test fun leastRecentlyUsedSpanEvictedAndLimitCanShrink() {
        val evictor=AdjustableAudioEvictor(12)
        val removed=mutableListOf<String>()
        val cache=java.lang.reflect.Proxy.newProxyInstance(
            androidx.media3.datasource.cache.Cache::class.java.classLoader,
            arrayOf(androidx.media3.datasource.cache.Cache::class.java)
        ){proxy,method,args ->
            if(method.name=="removeSpan") {
                val span=args[0] as androidx.media3.datasource.cache.CacheSpan
                removed+=span.key
                evictor.onSpanRemoved(proxy as androidx.media3.datasource.cache.Cache,span)
                null
            } else throw UnsupportedOperationException(method.name)
        } as androidx.media3.datasource.cache.Cache
        fun span(key:String,time:Long)=androidx.media3.datasource.cache.CacheSpan(key,0,6,time,java.io.File(key))
        val a=span("a",1);val b=span("b",2)
        evictor.onSpanAdded(cache,a);evictor.onSpanAdded(cache,b)
        evictor.onSpanTouched(cache,a,span("a",3))
        evictor.onSpanAdded(cache,span("c",4))
        assertEquals(listOf("b"),removed)
        evictor.limit=6;evictor.trim(cache)
        assertEquals(listOf("b","a"),removed)
        evictor.limit=0;evictor.trim(cache)
        assertEquals(listOf("b","a","c"),removed)
    }
}
