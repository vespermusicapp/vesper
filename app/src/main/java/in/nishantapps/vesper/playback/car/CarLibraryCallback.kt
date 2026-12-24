package `in`.nishantapps.vesper.playback.car

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommands
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.local.*
import `in`.nishantapps.vesper.data.playlists.NativePlaylistCodec
import `in`.nishantapps.vesper.playback.history.ListeningHistory
import `in`.nishantapps.vesper.playback.playbackItem
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

private const val EMPTY_ROOT="car:empty"
private const val AUTO_PACKAGE="com.google.android.projection.gearhead"
private const val ASSISTANT_PACKAGE="com.google.android.googlequicksearchbox"

/** One MediaLibrarySession fronts the actual Vesper player: no second decoder,
 * no independent queue and no network work in the library browser. */
@UnstableApi
internal class CarLibraryCallback(context:Context):MediaLibrarySession.Callback,AutoCloseable {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("record_room",Context.MODE_PRIVATE)
    private val history=ListeningHistory(app)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val indexMutex=Mutex()
    private var cached:CarLibraryIndex?=null
    private var cachedAt=0L
    private var cachedPermission=false
    private var cachedDiscovery=false
    private var cachedInputs:List<Any?> = emptyList()
    private val rootIds=listOf(CAR_SONGS,CAR_LIKED,CAR_RECENT,CAR_PLAYLISTS)

    private fun own(controller:MediaSession.ControllerInfo)=controller.uid==Process.myUid()
    private fun approvedCarClient(controller:MediaSession.ControllerInfo):Boolean {
        if(controller.packageName!=AUTO_PACKAGE && controller.packageName!=ASSISTANT_PACKAGE)return false
        return runCatching {
            val info=app.packageManager.getApplicationInfo(controller.packageName,0)
            // Media3 validates caller identity; verify the installed package/UID
            // as well. Do not authorize a package name supplied in connection hints.
            info.uid==controller.uid && (controller.isTrusted ||
                info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0 ||
                app.packageManager.checkSignatures(controller.packageName,"com.google.android.gms")==PackageManager.SIGNATURE_MATCH)
        }.getOrDefault(false)
    }
    private fun mayBrowse(controller:MediaSession.ControllerInfo)=own(controller)||approvedCarClient(controller)

    override fun onConnect(session:MediaSession,controller:MediaSession.ControllerInfo):MediaSession.ConnectionResult {
        if(own(controller))return MediaSession.ConnectionResult.AcceptedResultBuilder(session).build()
        val car=approvedCarClient(controller)
        if(!car && !controller.isTrusted && controller.uid!=Process.SYSTEM_UID &&
            !session.isMediaNotificationController(controller))return MediaSession.ConnectionResult.reject()
        val commands=Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE,Player.COMMAND_PREPARE,Player.COMMAND_STOP,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION,Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,Player.COMMAND_SEEK_BACK,Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA,Player.COMMAND_SET_REPEAT_MODE,Player.COMMAND_SET_SHUFFLE_MODE
        ).apply {
            if(car)addAll(Player.COMMAND_SET_MEDIA_ITEM,Player.COMMAND_CHANGE_MEDIA_ITEMS)
        }.build()
        if(car)Log.d("VesperCar","car_controller_connected")
        // Non-car trusted system/notification controllers retain transport, not
        // access to the private content tree or mutation by arbitrary URI.
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailablePlayerCommands(commands)
            .setAvailableSessionCommands(if(car)MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                else SessionCommands.Builder().build())
            .build()
    }

    private fun <T> task(block:suspend ()->T):ListenableFuture<T> {
        val result=SettableFuture.create<T>()
        val job=scope.launch {
            try { result.set(block()) }
            catch(e:CancellationException){result.cancel(false);throw e}
            catch(e:Exception){result.setException(e)}
        }
        job.invokeOnCompletion { if(job.isCancelled)result.cancel(false) }
        result.addListener({if(result.isCancelled)job.cancel()},MoreExecutors.directExecutor())
        return result
    }

    private suspend fun index(fresh:Boolean=false):CarLibraryIndex=withContext(Dispatchers.IO) {
        indexMutex.withLock {
            val permission=hasDeviceMusicPermission(app)
            val discover=prefs.getBoolean(DEVICE_INDEX_KEY,false)
            val likes=prefs.getStringSet("liked",emptySet()).orEmpty().toSet()
            val localRaw=prefs.getString("local",null)
            val playlistsRaw=prefs.getString("native_playlists",null)
            val copiesRaw=prefs.getString("downloaded_sources",null)
            val recent=history.read().filterNot{it.playlist}.sortedByDescending{it.playedAt ?: Long.MIN_VALUE}
                .mapNotNull{it.record.tracks.singleOrNull()?.id}
            val inputs=listOf(localRaw,playlistsRaw,copiesRaw,likes,recent)
            val now=SystemClock.elapsedRealtime()
            cached?.takeIf{!fresh && now-cachedAt<4000 && cachedPermission==permission &&
                cachedDiscovery==discover && cachedInputs==inputs}?.let{return@withLock it}
            val stored=readStoredLocalRecords(prefs).filter{r->
                r.tracks.singleOrNull()?.let{t->
                    val uri=Uri.parse(t.uri)
                    when(uri.scheme) {
                        "file" -> uri.path?.let{File(it).isFile && File(it).canRead()}==true
                        "content" -> uri.authority=="media" && permission ||
                            app.checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)==PackageManager.PERMISSION_GRANTED
                        else -> false
                    }
                }==true
            }
            val indexed=if(discover && permission) {
                try {
                    val device=DeviceMusicIndex(app)
                    val existing=stored.mapNotNull{it.tracks.singleOrNull()?.uri}.map(device::canonicalUri).toSet()
                    mergeDeviceMusic(device.scan().rows,existing)
                } catch(e:CancellationException){throw e}
                catch(_:Exception){emptyList()}
            } else emptyList()
            val copies=runCatching {
                val json=JSONObject(copiesRaw ?: "{}")
                json.keys().asSequence().associateWith{json.getString(it)}
            }.getOrDefault(emptyMap())
            CarLibraryIndex(stored+indexed,likes,recent,NativePlaylistCodec.decode(playlistsRaw),copies).also {
                cached=it;cachedAt=SystemClock.elapsedRealtime();cachedPermission=permission
                cachedDiscovery=discover;cachedInputs=inputs
            }
        }
    }

    private val fallbackArt get()=Uri.parse("android.resource://"+app.packageName+"/"+R.drawable.ic_vesper)
    private fun label(id:String):String=when(id) {
        CAR_ROOT -> app.getString(R.string.app_name)
        CAR_SONGS -> app.getString(R.string.ui_songs)
        CAR_LIKED -> app.getString(R.string.car_liked_songs)
        CAR_RECENT -> app.getString(R.string.ui_recently_played)
        CAR_PLAYLISTS -> app.getString(R.string.ui_playlists)
        else -> app.getString(R.string.app_name)
    }
    private fun folder(id:String,title:String=label(id)):MediaItem=MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true)
            .setIsPlayable(false).setArtworkUri(fallbackArt)
            .setMediaType(if(id==CAR_PLAYLISTS)MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
                else MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()).build()
    private fun groupItem(group:CarGroup):MediaItem {
        val title=group.playlist?.title ?: run {
            val start=(group.id.substringAfterLast(':').toIntOrNull() ?: 0)*CAR_GROUP_SIZE+1
            app.getString(R.string.car_song_range,start,start+group.songs.size-1)
        }
        return folder(group.id,title)
    }
    private fun browseItem(entry:CarEntry):MediaItem=MediaItem.Builder().setMediaId(entry.mediaId)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(entry.song.title.take(512))
            .setArtist(entry.song.artist.take(512)).setArtworkUri(fallbackArt)
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()

    override fun onGetLibraryRoot(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,
        params:LibraryParams?):ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(LibraryResult.ofItem(folder(if(mayBrowse(browser))CAR_ROOT else EMPTY_ROOT),params))

    override fun onGetChildren(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,parentId:String,
        page:Int,pageSize:Int,params:LibraryParams?):ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = task {
        if(!mayBrowse(browser)) {
            if(parentId==EMPTY_ROOT)LibraryResult.ofItemList(emptyList(),params)
            else LibraryResult.ofError(LibraryResult.RESULT_ERROR_PERMISSION_DENIED)
        } else if(page<0 || pageSize<=0) LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        else {
            val items=if(parentId==CAR_ROOT)rootIds.map{folder(it)} else {
                val tree=index()
                when(parentId) {
                    CAR_PLAYLISTS -> tree.playlistGroups.map(::groupItem)
                    else -> {
                        val group=tree.group(parentId)
                            ?: return@task LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                        val subgroups=tree.subgroups(parentId)
                        if(subgroups.isNotEmpty())subgroups.map(::groupItem)
                        else tree.entries(group).map(::browseItem)
                    }
                }
            }
            LibraryResult.ofItemList(carPage(items,page,pageSize),params)
        }
    }

    override fun onGetItem(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,
        mediaId:String):ListenableFuture<LibraryResult<MediaItem>> = task {
        if(!mayBrowse(browser))return@task LibraryResult.ofError(LibraryResult.RESULT_ERROR_PERMISSION_DENIED)
        val item=if(mediaId==CAR_ROOT || mediaId in rootIds)folder(mediaId)
        else index().let{tree->tree.entry(mediaId)?.let(::browseItem) ?: tree.group(mediaId)?.let(::groupItem)}
        item?.let{LibraryResult.ofItem(it,null)} ?: LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
    }

    override fun onSearch(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,query:String,
        params:LibraryParams?):ListenableFuture<LibraryResult<Void>> = task {
        if(!mayBrowse(browser))return@task LibraryResult.ofError(LibraryResult.RESULT_ERROR_PERMISSION_DENIED)
        val count=index().search(query).size
        session.notifySearchResultChanged(browser,query,count,params)
        LibraryResult.ofVoid(params)
    }

    override fun onGetSearchResult(session:MediaLibrarySession,browser:MediaSession.ControllerInfo,query:String,
        page:Int,pageSize:Int,params:LibraryParams?):ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = task {
        if(!mayBrowse(browser))return@task LibraryResult.ofError(LibraryResult.RESULT_ERROR_PERMISSION_DENIED)
        if(page<0 || pageSize<=0)return@task LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        LibraryResult.ofItemList(carPage(index().search(query),page,pageSize).map(::browseItem),params)
    }

    private fun actual(entry:CarEntry):MediaItem {
        val record=entry.group.playlist ?: entry.song
        val track=entry.song.tracks.single().withQueueOrigin(entry.song)
        val item=checkNotNull(playbackItem(app,record,track))
        // Keep the real media ID, scope and queue origin for RoomModel/history.
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon()
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()
    }
    private fun resolve(tree:CarLibraryIndex,item:MediaItem):CarEntry =
        tree.entry(item.mediaId) ?: item.requestMetadata.searchQuery?.let{tree.search(it).firstOrNull()}
        ?: throw IllegalArgumentException("Unknown car library item")

    private suspend fun verifyAvailable(entry:CarEntry)=withContext(Dispatchers.IO) {
        val uri=Uri.parse(entry.song.tracks.single().uri)
        val available=runCatching {
            when(uri.scheme) {
                "file" -> uri.path?.let{File(it).isFile && File(it).canRead()}==true
                "content" -> app.contentResolver.openAssetFileDescriptor(uri,"r")?.use{true}==true
                else -> false
            }
        }.getOrDefault(false)
        check(available){"Local audio is no longer available"}
    }

    override fun onAddMediaItems(session:MediaSession,controller:MediaSession.ControllerInfo,
        mediaItems:List<MediaItem>):ListenableFuture<List<MediaItem>> {
        if(own(controller) && mediaItems.none{it.mediaId.startsWith("car:")})
            return Futures.immediateFuture(mediaItems)
        return task {
            check(mayBrowse(controller))
            require(mediaItems.size<=CAR_GROUP_SIZE)
            val tree=index(fresh=true)
            mediaItems.map{request->resolve(tree,request).also{verifyAvailable(it)}.let(::actual)}
        }
    }

    override fun onSetMediaItems(session:MediaSession,controller:MediaSession.ControllerInfo,mediaItems:List<MediaItem>,
        startIndex:Int,startPositionMs:Long):ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        if(own(controller) && mediaItems.none{it.mediaId.startsWith("car:")})
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(mediaItems,startIndex,startPositionMs))
        return task {
            check(mayBrowse(controller))
            require(mediaItems.size in 1..CAR_GROUP_SIZE)
            val tree=index(fresh=true)
            val entries=mediaItems.map{resolve(tree,it)}
            val selected=entries[startIndex.coerceIn(entries.indices)]
            verifyAvailable(selected)
            val queue=if(entries.size==1) {
                // The selected song stays in its folder/playlist queue, even
                // when a legacy Android Auto client requests only its ID.
                val all=selected.group.songs
                val i=all.indexOfFirst{it.id==selected.song.id}
                val from=(i-CAR_GROUP_SIZE/2).coerceAtLeast(0)
                all.drop(from).take(CAR_GROUP_SIZE).map{CarEntry(selected.group,it)}
            } else entries
            val index=queue.indexOfFirst{it.mediaId==selected.mediaId}.coerceAtLeast(0)
            Log.d("VesperCar","car_queue_resolved size="+queue.size)
            MediaSession.MediaItemsWithStartPosition(queue.map(::actual),index,startPositionMs)
        }
    }

    override fun close(){scope.cancel()}
}
