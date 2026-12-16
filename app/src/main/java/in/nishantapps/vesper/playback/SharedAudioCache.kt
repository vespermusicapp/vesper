package `in`.nishantapps.vesper.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.datasource.FileDataSource
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSink
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.*
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.UUID
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicLong

internal val AUDIO_CACHE_LIMITS=listOf(0,128,256,512,1024)
private const val MIB=1024L*1024L
private const val FRESH_UNTIL="vesper.fresh_until"
private const val MAX_FRESH_SECONDS=900L
internal const val DEFAULT_AUDIO_CACHE_LIMIT_MB=0

/** Only a versioned audio-only progressive representation is reusable.
 * Never persist the signed URL, its credentials, or the requested quality's
 * label as a substitute for the actual returned representation. */
internal fun sharedAudioIdentity(videoId:String,stream:RemoteAudioStream):String? {
    if(!videoId.matches(Regex("[A-Za-z0-9_-]{11}")) ||
        stream.transport!=AudioTransport.DIRECT || !isAllowedMediaUrl(stream.url))return null
    val itag=stream.itag?.takeIf{it>0} ?: return null
    val length=stream.contentLength?.takeIf{it in 1..(256*MIB)} ?: return null
    val mime=(stream.reportedAudioMime ?: stream.mimeType)?.trim()?.lowercase(java.util.Locale.ROOT) ?: return null
    if(!mime.startsWith("audio/"))return null
    val versions=runCatching{URI(stream.url).rawQuery.orEmpty().split('&')
        .filter{it.startsWith("lmt=")}.map{it.substringAfter('=')}}.getOrNull() ?: return null
    val version=versions.singleOrNull()?.takeIf{it.matches(Regex("[0-9]{1,20}"))} ?: return null
    return digestCacheKey(listOf("yt-v1",videoId,itag,length,mime,version).joinToString("|"))
}

private fun digestCacheKey(value:String):String=MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}

/** Conservative freshness: cache only explicitly fresh, identity-encoded
 * responses. Never infer permission or freshness from the signed URL.
 * Cap reuse to 15 minutes, even if the provider specifies a longer age. */
internal fun audioCacheFreshSeconds(headers:Map<String,List<String>>,nowMs:Long=System.currentTimeMillis()):Long {
    fun values(name:String)=headers.entries.filter{it.key.equals(name,true)}.flatMap{it.value}
    val directives=values("Cache-Control").flatMap{it.split(',')}.map{it.trim()}
    val names=directives.map{it.substringBefore('=').trim().lowercase(java.util.Locale.ROOT)}
    if("no-store" in names || "no-cache" in names || "must-revalidate" in names ||
        values("Pragma").any{it.contains("no-cache",true)} ||
        values("Vary").flatMap{it.split(',')}.any{it.trim().isNotEmpty()} ||
        values("Content-Encoding").any{!it.trim().equals("identity",true)})return 0
    val ageValues=values("Age")
    val age=if(ageValues.isEmpty())0L else ageValues.singleOrNull()?.trim()?.toLongOrNull()?.takeIf{it>=0} ?: return 0
    val maxAge=directives.filter{it.substringBefore('=').trim().equals("max-age",true)}
        .singleOrNull()?.substringAfter('=',"")?.trim()?.trim('"')?.toLongOrNull()?.takeIf{it>0} ?: return 0
    // If Date is available, account for apparent age as well as Age.
    val dateValues=values("Date")
    val apparentAge=if(dateValues.isEmpty())0L else {
        val date=runCatching{java.time.ZonedDateTime.parse(dateValues.single(),
            java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()}.getOrNull() ?: return 0
        ((nowMs-date).coerceAtLeast(0L)+999L)/1000L
    }
    return (maxAge-maxOf(age,apparentAge)).coerceIn(0L,MAX_FRESH_SECONDS)
}

internal fun cacheableAudioResponse(headers:Map<String,List<String>>):Boolean=audioCacheFreshSeconds(headers)>0

/** Reject expired deadlines and deadlines outside the bounded freshness window. */
internal fun audioCacheFresh(deadline:Long,now:Long):Boolean =
    deadline>now && deadline-now<=MAX_FRESH_SECONDS*1000L

/** Media3 invokes this under its cache lock. No calls into the manager here. */
@UnstableApi
internal class AdjustableAudioEvictor(var limit:Long):CacheEvictor {
    private val spans=TreeSet<CacheSpan>(compareBy<CacheSpan>{it.lastTouchTimestamp}.thenBy{it.key}.thenBy{it.position})
    private var bytes=0L
    override fun requiresCacheSpanTouches()=true
    override fun onCacheInitialized()=Unit
    override fun onStartFile(cache:Cache,key:String,position:Long,length:Long){trim(cache,length.coerceAtLeast(0L))}
    override fun onSpanAdded(cache:Cache,span:CacheSpan){if(spans.add(span))bytes+=span.length;trim(cache)}
    override fun onSpanRemoved(cache:Cache,span:CacheSpan){if(spans.remove(span))bytes-=span.length}
    override fun onSpanTouched(cache:Cache,oldSpan:CacheSpan,newSpan:CacheSpan){onSpanRemoved(cache,oldSpan);onSpanAdded(cache,newSpan)}
    fun trim(cache:Cache,extra:Long=0L) {
        while(bytes+extra>limit && spans.isNotEmpty()) {
            val first=spans.first()
            cache.removeSpan(first)
            if(spans.contains(first))break
        }
    }
}

internal data class AudioCacheStats(val limitMb:Int,val bytes:Long,val hitBytes:Long,val clearing:Boolean,
    val upstreamBytes:Long=0L,val fallbackCount:Long=0L,val available:Boolean=true)

/** One cache per process, shared by both playback decks. All operations which
 * touch disk are called on loader workers or Dispatchers.IO, never the UI. */
@UnstableApi
internal class SharedAudioCache(
    private val app:Context,
    private val prefs:SharedPreferences=app.getSharedPreferences("stream_audio_cache",Context.MODE_PRIVATE),
    private val directory:File=File(app.cacheDir,"stream-audio-v1"),
    private val currentScope:()->String={playbackScope(app)},
    private val nowMs:()->Long=System::currentTimeMillis,
    private val fileSource:DataSource.Factory=DataSource.Factory{FileDataSource()},
    private val writerFactory:(Cache)->DataSink={CacheDataSink.Factory().setCache(it).setFragmentSize(MIB).createDataSink()}
) {
    companion object {
        @Volatile private var instance:SharedAudioCache?=null
        fun of(context:Context):SharedAudioCache=instance ?: synchronized(this) {
            instance ?: SharedAudioCache(context.applicationContext).also{instance=it}
        }
    }
    @Volatile private var limitMb=prefs.getInt("limit_mb",DEFAULT_AUDIO_CACHE_LIMIT_MB)
        .takeIf{it in AUDIO_CACHE_LIMITS} ?: DEFAULT_AUDIO_CACHE_LIMIT_MB
    val enabled:Boolean get()=limitMb!=0
    val reuseEpoch:String get()=epoch
    @Volatile private var epoch=prefs.getString("epoch",null) ?: UUID.randomUUID().toString()
    private var scope=currentScope()
    private var cache:SimpleCache?=null
    private var evictor:AdjustableAudioEvictor?=null
    private var active=0
    private val activeKeys=mutableMapOf<String,Int>()
    private var pending=false
    private val hitBytes=AtomicLong()
    private val upstreamBytes=AtomicLong()
    private val fallbackCount=AtomicLong()
    private var storageFailed=false
    private fun prefix()=digestCacheKey(epoch+"|"+scope)+":"
    private fun rotate() {
        epoch=UUID.randomUUID().toString()
        prefs.edit().putString("epoch",epoch).apply()
        pending=true
    }
    private fun refreshScope() {
        val now=currentScope()
        if(now!=scope){scope=now;rotate()}
    }
    private fun initialize():SimpleCache? {
        cache?.let{return it}
        if(!enabled && !directory.exists())return null
        return try {
            val e=AdjustableAudioEvictor(limitMb*MIB)
            val c=SimpleCache(directory,e,StandaloneDatabaseProvider(app))
            try{c.checkInitialization()}catch(ex:Exception){c.release();throw ex}
            evictor=e;cache=c;storageFailed=false
            // Save the namespace so unchanged-account replays survive restart.
            prefs.edit().putString("epoch",epoch).apply()
            c
        } catch(_:Exception){storageFailed=true;debugPlayback("audio_cache_unavailable");null}
    }
    // Clear retired/expired keys independently. A long-lived reader of a
    // different track cannot keep old account namespaces on disk forever.
    private fun removeKey(c:SimpleCache,key:String) {
        c.removeResource(key)
        if(key in c.keys)c.applyContentMetadataMutations(key,ContentMetadataMutations()
            .remove(FRESH_UNTIL).remove(ContentMetadata.KEY_CONTENT_LENGTH)
            .remove(ContentMetadata.KEY_REDIRECTED_URI))
    }
    private fun purge(c:SimpleCache) {
        val keep=prefix()
        val now=nowMs()
        pending=false
        c.keys.filter{limitMb==0 || !it.startsWith(keep) ||
            !audioCacheFresh(c.getContentMetadata(it).get(FRESH_UNTIL,0L),now)}.forEach{key->
            if((activeKeys[key] ?: 0)>0)pending=true else removeKey(c,key)
        }
        synchronized(c) {
            val e=evictor
            val target=limitMb*MIB
            if(e!=null && e.limit!=target) {
                if(active==0 || target>=e.limit){e.limit=target;e.trim(c)}
                else pending=true
            }
        }
    }
    private fun cleanup(c:SimpleCache) {
        try{purge(c);storageFailed=false}
        catch(_:Exception){pending=true;storageFailed=true;debugPlayback("audio_cache_cleanup_failed")}
    }
    @Synchronized fun stats():AudioCacheStats {
        refreshScope()
        val c=initialize()
        if(c!=null)cleanup(c)
        return AudioCacheStats(limitMb,c?.cacheSpace ?: 0L,hitBytes.get(),pending,
            upstreamBytes.get(),fallbackCount.get(),!storageFailed)
    }
    @Synchronized fun setLimit(value:Int) {
        require(value in AUDIO_CACHE_LIMITS)
        limitMb=value
        prefs.edit().putInt("limit_mb",value).apply()
        if(value==0)rotate()
        initialize()?.let(::cleanup)
    }
    @Synchronized fun clear() {
        refreshScope();rotate()
        initialize()?.let(::cleanup)
    }
    /** Releases a quiescent instance. Production uses the process singleton. */
    @Synchronized internal fun close() {
        check(active==0){"Cache readers still active"}
        cache?.release()
        cache=null;evictor=null
    }
    private data class Lease(val cache:SimpleCache,val key:String)
    @Synchronized private fun acquire(expectedScope:String,identity:String):Lease? {
        refreshScope()
        if(limitMb==0 || scope!=expectedScope)return null
        val c=initialize() ?: return null
        if(active==0 || pending)cleanup(c)
        val key=prefix()+identity
        val deadline=c.getContentMetadata(key).get(FRESH_UNTIL,0L)
        if(!audioCacheFresh(deadline,nowMs())) {
            val hasBytes=c.getCachedSpans(key).isNotEmpty()
            // Don't remove an expired representation from underneath a reader.
            // A new open bypasses it until its existing leases are closed.
            if((activeKeys[key] ?: 0)>0 && (hasBytes || deadline!=0L))return null
            if((activeKeys[key] ?: 0)==0 && (hasBytes || deadline!=0L)) {
                removeKey(c,key)
            }
        }
        active++
        activeKeys[key]=(activeKeys[key] ?: 0)+1
        return Lease(c,key)
    }
    @Synchronized private fun release(key:String) {
        val count=activeKeys[key] ?: return
        if(count<=1)activeKeys.remove(key) else activeKeys[key]=count-1
        active=(active-1).coerceAtLeast(0)
        if(pending || count<=1)cache?.let(::cleanup)
    }
    @Synchronized private fun invalidateLease(key:String) {
        pending=true
        runCatching{cache?.applyContentMetadataMutations(key,ContentMetadataMutations().set(FRESH_UNTIL,-1L))}
            .onFailure{storageFailed=true}
    }
    /** Cache access is downstream of normal provider resolution, never an
     * offline resolver. Cache misses reuse exactly the validated upstream. */
    fun wrap(upstream:DataSource.Factory,expectedScope:String,identity:String,
             stableUri:Uri,valid:()->Boolean,authorize:()->Boolean):DataSource.Factory=DataSource.Factory {
        object:DataSource {
            private val listeners=mutableListOf<TransferListener>()
            private var delegate:DataSource?=null
            private var leasedKey:String?=null
            private var request:DataSpec?=null
            private var delivered=0L
            private var openedLength=-1L
            private fun isCacheIo(e:Throwable)=generateSequence(e){it.cause}.take(12).any{
                it is Cache.CacheException || it is androidx.media3.datasource.FileDataSource.FileDataSourceException
            }
            private fun createOrigin():DataSource {
                val source=upstream.createDataSource()
                return object:DataSource by source {
                    // Kotlin delegation does not forward Java interface defaults.
                    // Cache eligibility must see the actual upstream HTTP headers.
                    override fun getResponseHeaders():Map<String,List<String>> = source.responseHeaders
                    override fun read(buffer:ByteArray,offset:Int,length:Int):Int =
                        source.read(buffer,offset,length).also{if(it>0)upstreamBytes.addAndGet(it.toLong())}
                }
            }
            private fun bypass(spec:DataSpec):Long {
                if(!valid())throw RemoteAudioUnavailable("Account changed. Retry playback.")
                val source=createOrigin()
                delegate=source
                listeners.forEach(source::addTransferListener)
                return try{source.open(spec)}catch(e:Exception){
                    runCatching{closeDelegate()};throw e
                }
            }
            private fun abandonCache() {
                leasedKey?.let(::invalidateLease)
                runCatching{closeDelegate()}
                fallbackCount.incrementAndGet()
                debugPlayback("audio_cache_bypass_io")
            }
            private fun closeDelegate(ignoreCacheCloseFailure:Boolean=false) {
                try{delegate?.close()}catch(e:IOException) {
                    val key=leasedKey
                    if(!ignoreCacheCloseFailure || key==null || !isCacheIo(e))throw e
                    // A flush/commit can fail after every requested byte was
                    // delivered. Discard that cache entry, not the playback.
                    invalidateLease(key)
                    fallbackCount.incrementAndGet()
                    debugPlayback("audio_cache_close_failed")
                }finally{delegate=null;leasedKey?.let{leasedKey=null;release(it)}}
            }
            override fun addTransferListener(listener:TransferListener){listeners.add(listener);delegate?.addTransferListener(listener)}
            override fun open(spec:DataSpec):Long {
                if(!valid())throw RemoteAudioUnavailable("Account changed. Retry playback.")
                request=spec
                delivered=0L
                val lease=try{acquire(expectedScope,identity)}catch(_:Exception){debugPlayback("audio_cache_unavailable");null}
                leasedKey=lease?.key
                try {
                    if(lease!=null && !authorize())throw RemoteAudioUnavailable("The audio representation changed. Retry playback.")
                    if(!valid())throw RemoteAudioUnavailable("Account changed. Retry playback.")
                    val origin=createOrigin()
                    delegate=if(lease==null)origin else {
                        val sink=object:DataSink {
                            private var writer:DataSink?=null
                            override fun open(dataSpec:DataSpec) {
                                // TeeDataSource opens the upstream before its sink.
                                val now=nowMs()
                                val seconds=audioCacheFreshSeconds(origin.responseHeaders,now)
                                val fresh=synchronized(lease.cache) {
                                    val previous=lease.cache.getContentMetadata(lease.key).get(FRESH_UNTIL,0L)
                                    // Do not extend the lifetime of previously cached spans.
                                    val deadline=if(seconds<=0 || previous<0)-1L else if(previous==0L)
                                        now+seconds*1000L else minOf(previous,now+seconds*1000L)
                                    lease.cache.applyContentMetadataMutations(lease.key,
                                        ContentMetadataMutations().set(FRESH_UNTIL,deadline))
                                    audioCacheFresh(deadline,now)
                                }
                                if(fresh && enabled) {
                                    writer=writerFactory(lease.cache)
                                    writer?.open(dataSpec)
                                }
                            }
                            override fun write(buffer:ByteArray,offset:Int,length:Int){writer?.write(buffer,offset,length)}
                            override fun close(){try{writer?.close()}finally{writer=null}}
                        }
                        CacheDataSource(lease.cache,origin,fileSource.createDataSource(),sink,
                            CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR,object:CacheDataSource.EventListener {
                                override fun onCachedBytesRead(cacheSizeBytes:Long,cachedBytesRead:Long){
                                    hitBytes.addAndGet(cachedBytesRead)
                                    debugPlayback("audio_cache_hit_bytes="+cachedBytesRead)
                                }
                                override fun onCacheIgnored(reason:Int){debugPlayback("audio_cache_ignored="+reason)}
                            },CacheKeyFactory{lease.key})
                    }
                    val source=checkNotNull(delegate)
                    listeners.forEach(source::addTransferListener)
                    openedLength=source.open(if(lease==null)spec else spec.buildUpon().setUri(stableUri)
                        .setKey(lease.key).setFlags(spec.flags or DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION or
                            DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN).build())
                    return openedLength
                } catch(e:Exception){
                    val retry=leasedKey!=null && isCacheIo(e)
                    if(!retry){runCatching{closeDelegate()};request=null;throw e}
                    abandonCache()
                    openedLength=bypass(spec)
                    return openedLength
                }
            }
            override fun read(buffer:ByteArray,offset:Int,length:Int):Int {
                if(length==0)return 0
                if(!valid())throw RemoteAudioUnavailable("Account changed. Retry playback.")
                if(openedLength>=0 && delivered>=openedLength)return androidx.media3.common.C.RESULT_END_OF_INPUT
                val n=try{checkNotNull(delegate).read(buffer,offset,length)}catch(e:IOException){
                    if(leasedKey==null || !isCacheIo(e))throw e
                    abandonCache()
                    val spec=checkNotNull(request)
                    bypass(if(openedLength>=0)spec.subrange(delivered,openedLength-delivered) else spec.subrange(delivered))
                    checkNotNull(delegate).read(buffer,offset,length)
                }
                if(n>0)delivered+=n
                return n
            }
            override fun getUri():Uri=stableUri
            override fun getResponseHeaders()=delegate?.responseHeaders.orEmpty()
            override fun close(){try{closeDelegate(ignoreCacheCloseFailure=true)}finally{request=null;delivered=0;openedLength=-1}}
        }
    }
}
