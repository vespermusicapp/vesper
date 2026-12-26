package `in`.nishantapps.vesper.fixtures

import android.content.Context
import android.net.Uri
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.local.DEVICE_INDEX_KEY
import `in`.nishantapps.vesper.data.playlists.NativePlaylist
import `in`.nishantapps.vesper.data.playlists.NativePlaylistCodec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Metadata and empty placeholder files, never recordings or downloaded music. */
internal class IsolatedLibraryFixture(private val context:Context):AutoCloseable {
    init { check(context.packageName.endsWith(".cachecheck")) }
    private val prefs=context.getSharedPreferences("record_room",0)
    private val previousLocal=prefs.getString("local",null)
    private val previousPlaylists=prefs.getString("native_playlists",null)
    private val previousLikes=prefs.getStringSet("liked",null)?.toSet()
    private val previousCopies=prefs.getString("downloaded_sources",null)
    private val previousDownloads=prefs.getStringSet("downloaded_audio",null)?.toSet()
    private val previousIndex=prefs.getBoolean(DEVICE_INDEX_KEY,false)
    private val directory=File(context.filesDir,"verification-fixture-"+UUID.randomUUID()).apply{check(mkdirs())}
    val first=song("local-00000000-0000-0000-0000-000000000101","Amber skies","Vesper test collection")
    val second=song("local-00000000-0000-0000-0000-000000000102","Quiet horizon","Vesper test collection")
    val playlist=NativePlaylist("vesper-playlist-00000000-0000-0000-0000-000000000103","Roadside collection",
        tracks=listOf(second.tracks.single(),first.tracks.single()))
    init {
        val rows=JSONArray(listOf(first,second).map{r->JSONObject().put("id",r.id).put("title",r.title)
            .put("artist",r.artist).put("art","").put("uri",r.tracks.single().uri).put("seconds",r.tracks.single().seconds)
            .put("colors",JSONArray(listOf(-3857757,-15198178)))})
        check(prefs.edit().putString("local",rows.toString()).putString("native_playlists",NativePlaylistCodec.encode(listOf(playlist)))
            .putStringSet("liked",setOf(first.id)).putString("downloaded_sources","{}").putStringSet("downloaded_audio",emptySet())
            .putBoolean(DEVICE_INDEX_KEY,false).commit())
    }
    private fun song(id:String,title:String,artist:String):Record {
        val file=File(directory,"$id.fixture").apply{createNewFile()}
        return Record(id,title,artist,Source.LOCAL,"Local audio",
            tracks=listOf(Track(title,180,Uri.fromFile(file).toString(),id,artist=artist)))
    }
    override fun close(){
        check(context.packageName.endsWith(".cachecheck"))
        prefs.edit().putString("local",previousLocal).putString("native_playlists",previousPlaylists)
            .putStringSet("liked",previousLikes).putString("downloaded_sources",previousCopies)
            .putStringSet("downloaded_audio",previousDownloads).putBoolean(DEVICE_INDEX_KEY,previousIndex).commit()
        directory.deleteRecursively()
    }
}
