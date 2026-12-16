package `in`.nishantapps.vesper.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import org.junit.*
import org.junit.Assert.*

@UnstableApi
class FlacRangeReuseDeviceTest {
    private val data=ByteArray(1024*1024){((it*31) xor (it ushr 7)).toByte()}
    private val memory=FlacRangeMemory()
    private val uri=Uri.parse("vesper-test://generated/ranges")
    private var clock=100_000L
    private val expected=FlacReuseProof("fixture-v1",data.size.toLong(),clock+60_000)
    private var allowed=true
    private var enabled=true
    private var authorized=true
    private var fresh=true
    private var originVersion="fixture-v1"
    private var changeAt:Long?=null
    private var upstreamBytes=0L
    private val opens=mutableListOf<Long>()
    @Before fun setup(){
        check(InstrumentationRegistry.getInstrumentation().targetContext.packageName.endsWith(".cachecheck"))
        memory.selectNamespace("fixture-account")
    }
    private fun source():DataSource {
        val raw=ByteArrayDataSource(data)
        var proof:FlacReuseProof?=null
        val origin=object:DataSource by raw {
            override fun open(dataSpec:DataSpec):Long {
                opens+=dataSpec.position
                if(!authorized)throw AuthorizedFlacFailure("test_denied")
                val version=if(changeAt==dataSpec.position)"fixture-v2" else originVersion
                proof=if(fresh)expected.copy(representation=version,freshUntil=clock+60_000) else null
                return raw.open(dataSpec)
            }
            override fun read(buffer:ByteArray,offset:Int,length:Int)=raw.read(buffer,offset,length)
                .also{if(it>0)upstreamBytes+=it}
        }
        return FlacRangeReuseSource(origin,{proof},expected,memory,"fixture-account",
            valid={allowed},enabled={enabled},now={clock})
    }
    private fun spec(start:Long,length:Long)=DataSpec.Builder().setUri(uri).setPosition(start).setLength(length).build()
    private fun read(start:Int,length:Int):ByteArray {
        val source=source()
        try {
            assertEquals(length.toLong(),source.open(spec(start.toLong(),length.toLong())))
            val out=ByteArrayOutputStream()
            val buffer=ByteArray(32768)
            while(true){
                val n=source.read(buffer,0,buffer.size)
                if(n==C.RESULT_END_OF_INPUT)break
                assertTrue(n>0);out.write(buffer,0,n)
            }
            assertEquals(0,source.read(buffer,0,0))
            return out.toByteArray()
        }finally{source.close()}
    }
    @Test fun overlappingDecksReusePrefixAndResumeAtExactOffset() {
        val first=256*1024
        val secondStart=64*1024
        val secondLength=512*1024
        assertArrayEquals(data.copyOfRange(0,first),read(0,first))
        assertArrayEquals(data.copyOfRange(secondStart,secondStart+secondLength),read(secondStart,secondLength))
        assertEquals(listOf(0L,secondStart.toLong(),first.toLong()),opens)
        assertEquals((secondStart+secondLength).toLong(),upstreamBytes)
        println("FLAC_FIXTURE reused_bytes="+(first-secondStart))
    }
    @Test fun fullHitStillRequiresOriginAuthorization() {
        assertArrayEquals(data.copyOfRange(0,65536),read(0,65536))
        assertArrayEquals(data.copyOfRange(0,65536),read(0,65536))
        assertEquals(listOf(0L,0L),opens)
        assertEquals(65536L,upstreamBytes)
        authorized=false
        try{read(0,65536);fail("Authorization denial must not use cache")}catch(e:AuthorizedFlacFailure){assertEquals("test_denied",e.reason)}
        assertEquals(65536L,upstreamBytes)
    }
    @Test fun changedVersionAtHoleNeverSplicesBytes() {
        read(0,65536)
        changeAt=65536
        try{read(0,131072);fail("Changed representation")}catch(e:AuthorizedFlacFailure){assertEquals("representation_changed",e.reason)}
        assertEquals(65536L,upstreamBytes)
    }
    @Test fun mismatchedOrNonFreshResponsesUseNormalRead() {
        read(0,65536)
        originVersion="fixture-v2"
        assertArrayEquals(data.copyOfRange(0,65536),read(0,65536))
        originVersion="fixture-v1";fresh=false
        assertArrayEquals(data.copyOfRange(0,65536),read(0,65536))
        fresh=true;enabled=false
        assertArrayEquals(data.copyOfRange(0,65536),read(0,65536))
        assertEquals(4*65536L,upstreamBytes)
    }
    @Test fun cacheClearExpiryAndScopeChangeCannotReuseOldBytes() {
        read(0,65536)
        memory.clear()
        assertArrayEquals(data.copyOfRange(0,65536),read(0,65536))
        memory.selectNamespace("fixture-account")
        read(0,65536)
        clock+=60_001
        assertArrayEquals(data.copyOfRange(0,65536),read(0,65536))
        assertEquals(4*65536L,upstreamBytes)
        allowed=false
        try{read(0,65536);fail("Scope changed")}catch(e:AuthorizedFlacFailure){assertEquals("session_changed",e.reason)}
    }
}
