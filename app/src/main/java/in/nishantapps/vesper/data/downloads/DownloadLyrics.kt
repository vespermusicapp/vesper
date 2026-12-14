package `in`.nishantapps.vesper.data.downloads

import android.content.Context
import android.util.AtomicFile
import `in`.nishantapps.vesper.playback.lyrics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** Private lyrics saved with an authorized audio download, not a temporary lyrics cache. */
internal object DownloadedLyricsCodec {
    const val MAX_BYTES=1024*1024
    fun encode(scope:String,seconds:Int,value:RichLyrics):String?=runCatching {
        if(seconds !in 1..3600)return null
        val content=OfflineLyricsCodec.encode(value)
        if(OfflineLyricsCodec.decode(content,seconds)==null)return null
        JSONObject().put("scope",scope).put("seconds",seconds)
            .put("lyrics",JSONObject(content)).toString().takeIf { it.toByteArray().size<=MAX_BYTES }
    }.getOrNull()

    fun decode(raw:String,scope:String,seconds:Int):RichLyrics?=runCatching {
        if(raw.length>MAX_BYTES || seconds !in 1..3600)return null
        val doc=JSONObject(raw)
        val savedSeconds=doc.optInt("seconds",0)
        if(doc.optString("scope")!=scope || savedSeconds !in 1..3600 || abs(savedSeconds-seconds)>2)return null
        OfflineLyricsCodec.decode(doc.getJSONObject("lyrics").toString(),savedSeconds)
    }.getOrNull()
}

internal object DownloadLyrics {
    private const val TIMEOUT_MS=20_000L
    private val aggregator=LyricsAggregator()
    private val order=listOf(LyricsSource.BETTER,LyricsSource.PAXSENIX,LyricsSource.LYRICSPLUS,
        LyricsSource.UNISON,LyricsSource.SIMPMUSIC,LyricsSource.QQ,LyricsSource.KUGOU)
    private fun keys(scope:String,trackId:String,seconds:Int):List<LyricLineKey> =
        listOf(seconds,seconds+1,seconds-1,seconds+2,seconds-2).filter{it in 1..3600}.distinct()
            .map{LyricLineKey(scope,trackId,it)}

    internal fun file(directory:File,savedId:String):File? =
        savedId.takeIf(::validSavedAudioId)?.let { File(directory,"$it.download.json") }

    /** Prefer an already-saved private copy; preserve the best result even if a provider times out. */
    suspend fun capture(context:Context,scope:String,trackId:String,videoId:String?,title:String,
        artist:String,album:String,seconds:Int):RichLyrics? {
        if(seconds !in 1..3600 || title.isBlank() || artist.isBlank() || artist=="Offline audio")return null
        val results=mutableMapOf<LyricsSource,RichLyrics>()
        val existing=withContext(Dispatchers.IO) {
            val store=OfflineLyrics(lyricsDirectory(context))
            keys(scope,trackId,seconds).firstNotNullOfOrNull(store::read)
        }
        if(existing!=null)results[existing.provider]=existing
        if(existing?.hasWordTiming==true)return existing
        try {
            withTimeoutOrNull(TIMEOUT_MS) {
                val query=LyricQuery(videoId?.takeIf{REMOTE_TRACK_ID.matches(it)},title.take(200),
                    artist.take(200),album.take(200),seconds)
                aggregator.lookup(query,LyricsSource.defaults) { source,result->
                    if(result!=null)results[source]=result
                }
                if(bestLyrics(results.values.toList(),order)?.hasWordTiming!=true)
                    aggregator.lookup(query,setOf(LyricsSource.LYRICSPLUS)) { source,result->
                        if(result!=null)results[source]=result
                    }
            }
        } catch(cancel:CancellationException) { throw cancel }
        catch(_:Exception) { /* Keep any completed provider result. */ }
        return bestLyrics(results.values.toList(),order)
    }

    /** One canonical file per saved audio ID, usable from either library or original song. */
    @Synchronized fun save(context:Context,scope:String,savedId:String,seconds:Int,value:RichLyrics):Boolean=runCatching {
        val target=file(lyricsDirectory(context),savedId) ?: return false
        val text=DownloadedLyricsCodec.encode(scope,seconds,value) ?: return false
        val parent=target.parentFile ?: return false
        if(!parent.isDirectory && !parent.mkdirs())return false
        val atomic=AtomicFile(target)
        val out=atomic.startWrite()
        try {out.write(text.toByteArray());atomic.finishWrite(out)}
        catch(e:Exception){atomic.failWrite(out);throw e}
        true
    }.getOrDefault(false)

    @Synchronized fun read(context:Context,scope:String,savedId:String,seconds:Int):RichLyrics?=runCatching {
        val target=file(lyricsDirectory(context),savedId) ?: return null
        if(!target.isFile || target.length()>DownloadedLyricsCodec.MAX_BYTES)return null
        DownloadedLyricsCodec.decode(target.readText(),scope,seconds)
    }.getOrNull()

    @Synchronized fun removeSaved(context:Context,savedId:String) {
        file(lyricsDirectory(context),savedId)?.let { AtomicFile(it).delete() }
    }

    /** Remove legacy per-track lyric copies together with the audio file. */
    fun forget(context:Context,scope:String,trackId:String,seconds:Int) {
        if(seconds !in 1..3600)return
        runCatching {
            val store=OfflineLyrics(lyricsDirectory(context))
            keys(scope,trackId,seconds).forEach(store::remove)
        }
    }

    fun directory(context:Context):File=lyricsDirectory(context)
}
