package `in`.nishantapps.vesper.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.security.MessageDigest

internal fun flacFingerprint(value:String):String=MessageDigest.getInstance("SHA-256")
    .digest(value.encodeToByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}

internal data class FlacReuseProof(val representation:String,val total:Long,val freshUntil:Long)

/** Require a strong validator, exact byte representation and explicit freshness.
 * URL identity is hashed in RAM only; changed signed resource URLs are misses. */
internal fun flacReuseProof(headers:Map<String,List<String>>,resourceFingerprint:String,
                            full:Boolean,position:Long,bodyLength:Long,now:Long):FlacReuseProof? {
    fun values(name:String)=headers.entries.filter{it.key.equals(name,true)}.flatMap{it.value}
    fun header(name:String)=values(name).singleOrNull()
    if(values("Content-Range").size>1 || values("Content-Length").size>1)return null
    val tag=header("ETag")?.trim()?.takeIf{it.length in 3..512 && it.startsWith('"') &&
        it.endsWith('"') && it.substring(1,it.lastIndex).none{c->c=='"' || c.code<33 || c.code==127}} ?: return null
    val total=flacObjectLength(header("Content-Range"),bodyLength,full)?.takeIf{it in 42..(256L*1024*1024)} ?: return null
    if(bodyLength<=0)return null
    if(full) {
        if(position!=0L || bodyLength!=total || header("Content-Range")!=null)return null
    } else {
        val match=Regex("""bytes (\d+)-(\d+)/(\d+)""",RegexOption.IGNORE_CASE)
            .matchEntire(header("Content-Range").orEmpty().trim()) ?: return null
        val start=match.groupValues[1].toLongOrNull() ?: return null
        val end=match.groupValues[2].toLongOrNull() ?: return null
        if(start!=position || end<start || end-start+1!=bodyLength)return null
    }
    val seconds=audioCacheFreshSeconds(headers,now).coerceAtMost(60)
    if(seconds<=0)return null
    return FlacReuseProof(flacFingerprint("$resourceFingerprint|$tag|$total"),total,now+seconds*1000)
}

internal fun FlacReuseProof.matches(other:FlacReuseProof?,now:Long):Boolean =
    other!=null && representation==other.representation && total==other.total &&
        freshUntil>now && other.freshUntil>now

/** A short-lived bounded RAM window, shared by the two decks in one factory.
 * No disk writes, no background fetch, no waiting for another reader's hole. */
internal class FlacRangeMemory(private val limit:Int=8*1024*1024,private val maxEntries:Int=512) {
    private data class Key(val namespace:String,val representation:String,val position:Long)
    private data class Chunk(val data:ByteArray,val expires:Long)
    private val chunks=LinkedHashMap<Key,Chunk>(16,.75f,true)
    private var bytes=0
    private var namespace:String?=null
    private fun prune(now:Long) {
        val it=chunks.iterator()
        while(it.hasNext()){val e=it.next();if(e.value.expires<=now){bytes-=e.value.data.size;it.remove()}}
    }
    @Synchronized fun clear(){chunks.clear();bytes=0;namespace=null}
    @Synchronized fun selectNamespace(value:String) {
        if(namespace!=value){clear();namespace=value}
    }
    @Synchronized fun put(ns:String,proof:FlacReuseProof,position:Long,buffer:ByteArray,offset:Int,count:Int,now:Long) {
        if(ns!=namespace || count<=0 || count>limit || position<0 || position>proof.total-count || proof.freshUntil<=now)return
        prune(now)
        val key=Key(ns,proof.representation,position)
        val old=chunks.remove(key)
        if(old!=null)bytes-=old.data.size
        chunks[key]=Chunk(buffer.copyOfRange(offset,offset+count),proof.freshUntil)
        bytes+=count
        val it=chunks.iterator()
        while((bytes>limit || chunks.size>maxEntries) && it.hasNext()){bytes-=it.next().value.data.size;it.remove()}
    }
    @Synchronized fun read(ns:String,proof:FlacReuseProof,position:Long,buffer:ByteArray,offset:Int,count:Int,now:Long):Int {
        if(ns!=namespace || proof.freshUntil<=now || count<=0)return 0
        prune(now)
        val key=chunks.entries.asSequence().filter{(key,chunk)->key.namespace==ns &&
            key.representation==proof.representation && key.position<=position &&
            position-key.position<chunk.data.size}.maxByOrNull{it.key.position}?.key ?: return 0
        val chunk=chunks[key] ?: return 0
        val start=(position-key.position).toInt()
        val n=minOf(count,chunk.data.size-start)
        chunk.data.copyInto(buffer,offset,start,start+n)
        return n
    }
    @Synchronized fun size(now:Long):Int{prune(now);return bytes}
}

/** Every open still contacts the authorized origin, even on a complete RAM hit.
 * Reuse a completed prefix only after checking its representation. Once a hole
 * is reached, resume normal streaming at the exact byte position. */
@UnstableApi
internal class FlacRangeReuseSource(
    private val upstream:DataSource,
    private val responseProof:()->FlacReuseProof?,
    private val expected:FlacReuseProof,
    private val memory:FlacRangeMemory,
    private val namespace:String,
    private val valid:()->Boolean,
    private val enabled:()->Boolean,
    private val now:()->Long=System::currentTimeMillis
):DataSource by upstream {
    private var request:DataSpec?=null
    private var position=0L
    private var remaining=-1L
    private var opened=false
    private var readingPrefix=false
    private var usedCache=false
    private var proof:FlacReuseProof?=null
    private var hitBytes=0L
    private fun verify(){if(!valid())throw AuthorizedFlacFailure("session_changed")}
    override fun open(dataSpec:DataSpec):Long {
        verify()
        request=dataSpec;position=dataSpec.position;hitBytes=0;usedCache=false
        opened=true
        try {
            remaining=upstream.open(dataSpec)
            val actual=responseProof()
            proof=actual?.takeIf{expected.matches(it,now()) && remaining>=0 &&
                position<=it.total && remaining<=it.total-position}
            readingPrefix=enabled() && proof!=null
            return remaining
        } catch(e:Exception){runCatching{close()};throw e}
    }
    override fun getResponseHeaders()=if(opened)upstream.responseHeaders else emptyMap()
    override fun getUri()=request?.uri
    override fun read(buffer:ByteArray,offset:Int,length:Int):Int {
        if(length==0)return 0
        verify()
        if(remaining==0L)return C.RESULT_END_OF_INPUT
        val count=if(remaining>=0)minOf(length.toLong(),remaining).toInt() else length
        val p=proof
        if(readingPrefix && p!=null && enabled()) {
            val n=memory.read(namespace,p,position,buffer,offset,count,now())
            if(n>0) {
                if(opened){try{upstream.close()}finally{opened=false}}
                usedCache=true;hitBytes+=n;position+=n
                if(remaining>=0)remaining-=n
                return n
            }
        }
        readingPrefix=false
        if(!opened) {
            val original=checkNotNull(request)
            val next=original.subrange(position-original.position,remaining)
            opened=true
            val lengthAtHole=upstream.open(next)
            val actual=responseProof()
            // Never concatenate unverified bytes after a cached prefix.
            if(usedCache && (p==null || actual==null || p.representation!=actual.representation ||
                p.total!=actual.total || actual.freshUntil<=now() || lengthAtHole!=remaining))
                throw AuthorizedFlacFailure("representation_changed")
            proof=actual?.takeIf{expected.matches(it,now())}
        }
        val n=upstream.read(buffer,offset,count)
        if(n==C.RESULT_END_OF_INPUT && remaining>0)throw AuthorizedFlacFailure("truncated")
        if(n>0) {
            if(enabled())proof?.let{memory.put(namespace,it,position,buffer,offset,n,now())}
            position+=n
            if(remaining>=0)remaining-=n
        }
        return n
    }
    override fun close() {
        try{if(opened)upstream.close()}finally{
            if(hitBytes>0)debugPlayback("flac_ram_reused_bytes="+hitBytes)
            opened=false;request=null;proof=null;readingPrefix=false;usedCache=false;hitBytes=0
        }
    }
}
