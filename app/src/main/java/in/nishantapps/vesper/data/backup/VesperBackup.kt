package `in`.nishantapps.vesper.data.backup

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.data.playlists.*
import `in`.nishantapps.vesper.playback.history.*
import `in`.nishantapps.vesper.playback.audio.*
import `in`.nishantapps.vesper.ui.player.PlayerLayout
import `in`.nishantapps.vesper.ui.navigation.MiniPlayerStyle
import `in`.nishantapps.vesper.data.downloads.DownloadQuality
import org.json.JSONObject
import org.json.JSONArray
import org.json.JSONTokener
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import kotlin.math.abs

internal const val BACKUP_MAX_BYTES=8*1024*1024
private const val LIKES_LIMIT=2000
internal data class BackupSettings(
    val player:PlayerLayout,val mini:MiniPlayerStyle,val motion:Boolean,val hideNavigation:Boolean,
    val speed:Float,val pitch:Float,val audio:AudioPreferences,val adaptive:Boolean,
    val recovery:Boolean,val dataSaver:Boolean,val lowerQuality:Boolean,val downloadQuality:DownloadQuality
)
internal data class BackupTrack(val id:String,val title:String,val artist:String,val seconds:Int) {
    fun resolve(local:List<Record>):Track?=resolve(BackupLocalIndex(local))
    fun resolve(local:BackupLocalIndex):Track? {
        if(id.startsWith("yt-track-")) {
            val video=id.removePrefix("yt-track-")
            return Track(title,seconds,"https://music.youtube.com/watch?v=$video",id,artist=artist,
                origin=QueueTrackOrigin("yt-song-$video",title,artist,null,YouTubeKind.SONG,video))
        }
        fun matches(t:Track)=t.title.trim().equals(title.trim(),true) &&
            (artist.isBlank() || t.artist.orEmpty().trim().equals(artist.trim(),true)) &&
            (seconds==0 || abs(t.seconds.toLong()-seconds)<=2)
        val tracks=local.byTitle[title.trim().lowercase(java.util.Locale.ROOT)].orEmpty()
        return tracks.firstOrNull{it.id==id && matches(it)} ?: tracks.filter(::matches).singleOrNull()
    }
    fun record(local:List<Record>):Record?=record(BackupLocalIndex(local))
    fun record(local:BackupLocalIndex):Record? {
        val track=resolve(local) ?: return null
        if(!track.isRemoteTrack)return local.records[track.id]
        val video=track.id.removePrefix("yt-track-")
        return Record("yt-song-$video",title,artist,Source.YOUTUBE,"Song",tracks=listOf(track),
            remoteKind=YouTubeKind.SONG,remoteId=video)
    }
    companion object {
        fun from(track:Track):BackupTrack?=BackupTrack(track.id,track.title.take(512),
            track.artist.orEmpty().take(512),track.seconds.coerceIn(0,86400)).takeIf{validTrackId(it.id) && it.title.isNotBlank()}
    }
}
internal class BackupLocalIndex(local:List<Record>) {
    private val safe=local.filter{r->r.tracks.singleOrNull()?.let{!it.isRemoteTrack &&
        (it.uri.startsWith("content://") || it.uri.startsWith("file://"))}==true}
    val records=safe.associateBy{it.tracks.single().id}
    val byTitle=safe.map{it.tracks.single().withQueueOrigin(it)}
        .groupBy{it.title.trim().lowercase(java.util.Locale.ROOT)}
}
private fun validTrackId(id:String)=id.matches(Regex("yt-track-[A-Za-z0-9_-]{11}")) ||
    id.matches(Regex("local-[a-fA-F0-9-]{36}"))
private fun validPlaylistId(id:String)=id.matches(Regex("vesper-playlist-[a-fA-F0-9-]{36}"))
internal data class BackupPlaylist(val id:String,val title:String,val description:String,val tracks:List<BackupTrack>)
internal data class BackupHistory(val track:BackupTrack,val playedAt:Long?)
internal data class VesperBackup(val createdAt:Long,val settings:BackupSettings?,
    val playlists:List<BackupPlaylist>,val likes:List<BackupTrack>,val history:List<BackupHistory>)
internal data class BackupSelection(val settings:Boolean=true,val playlists:Boolean=true,
    val likes:Boolean=true,val history:Boolean=true)
internal data class BackupMerge(val playlists:List<NativePlaylist>,val likes:List<Record>,
    val history:List<ListeningEntry>,val addedPlaylists:Int,val addedLikes:Int,val addedHistory:Int,
    val skippedLocal:Int,val skippedPlaylists:Int)

/** No generic preference snapshots, account identifiers, URL fields, local paths,
 * remote continuation parameters, sync links or executable content. */
internal object VesperBackupCodec {
    private fun track(t:BackupTrack)=JSONObject().put("id",t.id).put("title",t.title)
        .put("artist",t.artist).put("seconds",t.seconds)
    private fun settings(s:BackupSettings)=JSONObject().put("player",s.player.name).put("mini",s.mini.name)
        .put("motion",s.motion).put("hideNavigation",s.hideNavigation).put("speed",s.speed.toDouble())
        .put("pitch",s.pitch.toDouble()).put("adaptive",s.adaptive).put("recovery",s.recovery)
        .put("dataSaver",s.dataSaver).put("lowerQuality",s.lowerQuality).put("downloadQuality",s.downloadQuality.name)
        .put("audio",JSONObject().put("quality",s.audio.quality.name).put("equalizer",s.audio.equalizer)
            .put("preset",s.audio.preset.name).put("bands",JSONArray(s.audio.bands))
            .put("normalize",s.audio.normalization).put("skipSilence",s.audio.skipSilence)
            .put("balance",s.audio.balance).put("crossfade",s.audio.crossfadeSeconds)
            .put("adaptiveCrossfade",s.audio.adaptiveCrossfade).put("leveling",s.audio.levelingTarget.name).put("parametric",s.audio.parametric.encode()))
    fun encode(backup:VesperBackup,selection:BackupSelection=BackupSelection()):String {
        val doc=JSONObject().put("format","vesper-backup").put("version",1).put("createdAt",backup.createdAt)
        if(selection.settings && backup.settings!=null)doc.put("settings",settings(backup.settings))
        if(selection.playlists)doc.put("playlists",JSONArray().apply{backup.playlists.take(PLAYLIST_LIMIT).forEach{p->
            put(JSONObject().put("id",p.id).put("title",p.title).put("description",p.description)
                .put("tracks",JSONArray().apply{p.tracks.take(PLAYLIST_TRACK_LIMIT).forEach{put(track(it))}}))
        }})
        if(selection.likes)doc.put("likes",JSONArray().apply{backup.likes.take(LIKES_LIMIT).forEach{put(track(it))}})
        if(selection.history)doc.put("history",JSONArray().apply{backup.history.take(HISTORY_LIMIT).forEach{
            put(JSONObject().put("track",track(it.track)).put("playedAt",it.playedAt ?: JSONObject.NULL))
        }})
        return doc.toString().also{require(it.toByteArray(Charsets.UTF_8).size<=BACKUP_MAX_BYTES)}
    }
    fun readBounded(input:InputStream):String {
        val out=ByteArrayOutputStream()
        val buffer=ByteArray(8192)
        while(true) {
            val n=input.read(buffer)
            if(n<0)break
            require(out.size()+n<=BACKUP_MAX_BYTES){"Backup exceeds size limit"}
            out.write(buffer,0,n)
        }
        return out.toString("UTF-8")
    }
    private fun text(o:JSONObject,key:String,max:Int,blank:Boolean=false):String {
        val s=o.get(key) as? String ?: error("Invalid text")
        require(s.length<=max && (blank || s.isNotBlank()))
        return s
    }
    private fun boolean(o:JSONObject,k:String)=o.get(k) as? Boolean ?: error("Invalid flag")
    private fun integer(o:JSONObject,k:String,min:Int,max:Int):Int {
        val n=o.get(k) as? Number ?: error("Invalid number")
        val d=n.toDouble()
        require(d.isFinite() && d>=min && d<=max && d==d.toInt().toDouble())
        return d.toInt()
    }
    private fun decimal(o:JSONObject,k:String,min:Float,max:Float):Float {
        val d=(o.get(k) as? Number ?: error("Invalid decimal")).toDouble()
        require(d.isFinite() && d>=min.toDouble() && d<=max.toDouble())
        return d.toFloat()
    }
    private fun timestamp(o:JSONObject,k:String):Long {
        val n=o.get(k) as? Number ?: error("Invalid timestamp")
        val d=n.toDouble()
        require(d.isFinite() && d>=1 && d<=253402300799999.0 && d==d.toLong().toDouble())
        return d.toLong()
    }
    private fun readTrack(o:JSONObject):BackupTrack {
        val id=text(o,"id",64)
        require(validTrackId(id))
        return BackupTrack(id,text(o,"title",512),text(o,"artist",512,true),integer(o,"seconds",0,86400))
    }
    private fun readSettings(o:JSONObject):BackupSettings {
        val a=o.getJSONObject("audio")
        val bands=a.getJSONArray("bands");require(bands.length()==5)
        val gains=(0 until 5).map{
            val n=bands.get(it) as? Number ?: error("Invalid gain")
            require(n.toDouble() in -6.0..6.0 && n.toDouble()==n.toInt().toDouble());n.toInt()
        }
        val audio=AudioPreferences(QualityPreference.valueOf(text(a,"quality",32)),
            boolean(a,"equalizer"),EqPreset.valueOf(text(a,"preset",32)),gains,
            boolean(a,"normalize"),boolean(a,"skipSilence"),integer(a,"balance",-100,100),
            integer(a,"crossfade",0,MAX_CROSSFADE_SECONDS),boolean(a,"adaptiveCrossfade"),
            LevelingTarget.valueOf(text(a,"leveling",32)),
            if(a.has("parametric")) requireNotNull(ParametricEq.decode(text(a,"parametric",128))) else ParametricEq())
        return BackupSettings(PlayerLayout.valueOf(text(o,"player",32)),MiniPlayerStyle.valueOf(text(o,"mini",32)),
            boolean(o,"motion"),boolean(o,"hideNavigation"),decimal(o,"speed",.5f,2f),decimal(o,"pitch",.75f,1.25f),
            audio,boolean(o,"adaptive"),boolean(o,"recovery"),boolean(o,"dataSaver"),boolean(o,"lowerQuality"),
            DownloadQuality.valueOf(text(o,"downloadQuality",32)))
    }
    private fun <T> array(o:JSONObject,k:String,limit:Int,parse:(JSONObject)->T):List<T> {
        if(!o.has(k))return emptyList()
        val a=o.getJSONArray(k);require(a.length()<=limit)
        return (0 until a.length()).map{parse(a.getJSONObject(it))}
    }
    fun decode(raw:String):VesperBackup {
        require(raw.toByteArray(Charsets.UTF_8).size<=BACKUP_MAX_BYTES)
        // Bound nesting before parsing untrusted JSON.
        var depth=0;var quoted=false;var escaped=false
        for(c in raw) {
            if(quoted) {
                if(escaped)escaped=false else if(c=='\\')escaped=true else if(c=='"')quoted=false
            } else when(c) {
                '"' -> quoted=true
                '{','[' -> {depth++;require(depth<=24)}
                '}',']' -> {depth--;require(depth>=0)}
            }
        }
        require(depth==0 && !quoted)
        val parser=JSONTokener(raw.removePrefix("\uFEFF"))
        val o=parser.nextValue() as? JSONObject ?: error("Invalid backup")
        require(parser.nextClean().code==0)
        require(o.optString("format")=="vesper-backup" && integer(o,"version",1,1)==1){"Unsupported backup format"}
        require(o.has("settings") || o.has("playlists") || o.has("likes") || o.has("history"))
        val lists=array(o,"playlists",PLAYLIST_LIMIT){p->
            val id=text(p,"id",64);require(validPlaylistId(id))
            val tracks=array(p,"tracks",PLAYLIST_TRACK_LIMIT,::readTrack)
            require(tracks.distinctBy{it.id}.size==tracks.size)
            BackupPlaylist(id,text(p,"title",100),text(p,"description",1000,true),tracks)
        }
        require(lists.distinctBy{it.id}.size==lists.size)
        return VesperBackup(timestamp(o,"createdAt"),if(o.has("settings"))readSettings(o.getJSONObject("settings")) else null,
            lists,array(o,"likes",LIKES_LIMIT,::readTrack).distinctBy{it.id},
            array(o,"history",HISTORY_LIMIT){BackupHistory(readTrack(it.getJSONObject("track")),
                if(it.isNull("playedAt"))null else timestamp(it,"playedAt"))})
    }
}

/** Merge rather than replacing existing data. Resolve local references only
 * against the receiving library. Existing playlist IDs and links stay intact. */
internal fun mergeBackup(backup:VesperBackup,selection:BackupSelection,local:List<Record>,
    existing:List<NativePlaylist>,liked:Set<String>,history:List<ListeningEntry>,
    zone:ZoneId=ZoneId.systemDefault()):BackupMerge {
    var skippedLocal=0
    var skippedPlaylists=0
    val lists=existing.toMutableList()
    val localIndex=BackupLocalIndex(local)
    var playlistSize=NativePlaylistCodec.encode(existing).length
    if(selection.playlists)for(p in backup.playlists) {
        if(lists.any{it.id==p.id} || lists.size>=PLAYLIST_LIMIT){skippedPlaylists++;continue}
        val tracks=p.tracks.mapNotNull{it.resolve(localIndex).also{t->if(t==null)skippedLocal++}}.distinctBy{it.id}
        val next=NativePlaylist(p.id,p.title,p.description,tracks=tracks)
        val cost=NativePlaylistCodec.encode(listOf(next)).length+1
        if(playlistSize+cost>PLAYLIST_STORAGE_LIMIT){skippedPlaylists++;continue}
        playlistSize+=cost
        lists+=next
    }
    val likes=if(selection.likes)backup.likes.mapNotNull{it.record(localIndex).also{r->if(r==null)skippedLocal++}}
        .distinctBy{it.id}.filterNot{it.id in liked} else emptyList()
    val additions=if(selection.history)backup.history.mapNotNull{h->
        h.track.record(localIndex)?.let{ListeningEntry(it,h.playedAt)}.also{if(it==null)skippedLocal++}
    } else emptyList()
    val keys=history.map{it.record.id to it.date(zone)}.toMutableSet()
    val combined=history.toMutableList()
    var added=0
    // Respect existing history and storage caps rather than silently pruning it.
    var historySize=ListeningHistoryCodec.encode(history,"true:00000000000000000000").length
    for(entry in additions.sortedByDescending{it.playedAt ?: Long.MIN_VALUE}) {
        val key=entry.record.id to entry.date(zone)
        if(combined.size>=HISTORY_LIMIT || key in keys)continue
        val cost=ListeningHistoryCodec.encode(listOf(entry),"true:00000000000000000000").length+1
        if(historySize+cost>512*1024)continue
        historySize+=cost
        keys+=key;combined+=entry;added++
    }
    return BackupMerge(lists,likes,combined.sortedByDescending{it.playedAt ?: Long.MIN_VALUE},
        lists.size-existing.size,likes.size,added,skippedLocal,skippedPlaylists)
}
