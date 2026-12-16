package `in`.nishantapps.vesper.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import `in`.nishantapps.vesper.core.model.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.UUID

internal const val DEVICE_INDEX_LIMIT=10000
internal const val DEVICE_INDEX_KEY="device_music_index"
internal fun deviceMusicPermission(sdk:Int=Build.VERSION.SDK_INT):String =
    if(sdk>=33)Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
internal fun hasDeviceMusicPermission(context:Context)=
    ContextCompat.checkSelfPermission(context,deviceMusicPermission())==PackageManager.PERMISSION_GRANTED

internal data class DeviceAudioRow(val uri:String,val title:String,val artist:String,
    val seconds:Int,val added:Long) {
    // Including DATE_ADDED reduces the chance of inheriting an ID when a
    // deleted MediaStore row is recycled for a different file.
    val id:String get()="local-"+UUID.nameUUIDFromBytes(("device-audio-v1|"+uri+"|"+added).toByteArray(Charsets.UTF_8))
    fun record()=Record(id,title,artist,Source.LOCAL,"Local audio",
        tracks=listOf(Track(title,seconds,uri,id,artist=artist)))
}
internal data class DeviceAudioScan(val rows:List<DeviceAudioRow>,val limited:Boolean)

/** No filesystem traversal, no artwork extraction, no copying. Only music
 * rows exposed by Android's MediaStore audio collection. */
internal class DeviceMusicIndex(private val context:Context) {
    private val resolver=context.contentResolver
    private val columns=arrayOf(MediaStore.Audio.Media._ID,MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.DURATION,MediaStore.Audio.Media.DATE_ADDED)
    fun volumes():List<Uri> = if(Build.VERSION.SDK_INT>=29)
        MediaStore.getExternalVolumeNames(context).sorted().map{MediaStore.Audio.Media.getContentUri(it)}
        else listOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)

    suspend fun scan():DeviceAudioScan {
        check(hasDeviceMusicPermission(context)){"Audio permission required"}
        val rows=ArrayList<DeviceAudioRow>()
        val coroutine=currentCoroutineContext()
        for(base in volumes()) {
            coroutine.ensureActive()
            val selection=MediaStore.Audio.Media.IS_MUSIC+" != 0 AND "+MediaStore.Audio.Media.DURATION+" > 0"+
                if(Build.VERSION.SDK_INT>=29)" AND "+MediaStore.Audio.Media.IS_PENDING+" = 0" else ""
            val cursor=resolver.query(base,columns,selection,null,
                MediaStore.Audio.Media.TITLE+" COLLATE NOCASE ASC, "+MediaStore.Audio.Media._ID+" ASC")
                ?: error("Audio index unavailable")
            cursor.use { c ->
                while(c.moveToNext()) {
                    coroutine.ensureActive()
                    val row=deviceAudioRow(c,base) ?: continue
                    if(rows.size>=DEVICE_INDEX_LIMIT) {
                        check(hasDeviceMusicPermission(context)){"Audio permission revoked"}
                        return DeviceAudioScan(rows,true)
                    }
                    rows+=row
                }
            }
        }
        check(hasDeviceMusicPermission(context)){"Audio permission revoked"}
        return DeviceAudioScan(rows,false)
    }

    /** Map Android document aliases to the corresponding MediaStore row when
     * the platform supports it. Do not compare filenames or private paths. */
    fun canonicalUri(raw:String):String {
        val original=Uri.parse(raw)
        if(original.scheme!="content")return raw
        val media=if(original.authority=="media")original else if(Build.VERSION.SDK_INT>=29)
            runCatching{MediaStore.getMediaUri(context,original)}.getOrNull() ?: return raw
        else return raw
        if(Build.VERSION.SDK_INT>=29 && media.pathSegments.firstOrNull()=="external") {
            return runCatching {
                val volume=resolver.query(media,arrayOf(MediaStore.MediaColumns.VOLUME_NAME),null,null,null)
                    ?.use{if(it.moveToFirst())it.getString(0) else null} ?: return@runCatching media.toString()
                val id=ContentUris.parseId(media)
                ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(volume),id).toString()
            }.getOrDefault(media.toString())
        }
        return media.toString()
    }
}

/** Cursor mapping is separate so the real Android Cursor implementation can
 * be exercised with generated rows without reading a user's music library. */
internal fun deviceAudioRow(c:Cursor,base:Uri):DeviceAudioRow? {
    val id=c.getLong(0)
    val duration=c.getLong(4)
    if(id<0 || duration<=0)return null
    val title=c.getString(1)?.trim()?.takeIf{it.isNotBlank() && it!="<unknown>"}
        ?: c.getString(3)?.substringBeforeLast('.')?.trim()?.takeIf{it.isNotBlank()} ?: "Local song"
    val artist=c.getString(2)?.trim()?.takeIf{it.isNotBlank() && it!="<unknown>"} ?: "Unknown artist"
    return DeviceAudioRow(ContentUris.withAppendedId(base,id).toString(),title.take(512),
        artist.take(512),(duration/1000).coerceIn(1,86400).toInt(),c.getLong(5).coerceAtLeast(0))
}

/** Keep stored imports and private downloads authoritative. URI aliases
 * supplied by the platform are deduplicated; similar titles aren't. */
internal fun mergeDeviceMusic(rows:List<DeviceAudioRow>,storedCanonicalUris:Set<String>):List<Record> =
    rows.asSequence().filterNot{it.uri in storedCanonicalUris}.distinctBy{it.uri}
        .sortedWith(compareBy<DeviceAudioRow>{it.title.lowercase(java.util.Locale.ROOT)}
            .thenBy{it.artist.lowercase(java.util.Locale.ROOT)}.thenBy{it.uri})
        .map(DeviceAudioRow::record).toList()
