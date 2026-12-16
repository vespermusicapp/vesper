package vesper.appfunctions

import android.content.Context
import androidx.annotation.RequiresApi
import androidx.appfunctions.*
import androidx.media3.common.Player
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.integrations.AssistantAccess
import `in`.nishantapps.vesper.integrations.PlaybackFunctionBridge
import `in`.nishantapps.vesper.integrations.assistantQueueRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Public, minimal track metadata. Never contains media IDs, URLs, artwork paths or credentials. */
@AppFunctionSerializable(isDescribedByKDoc=true)
data class AssistantTrack(
    /** Display title of the track. */
    val title:String,
    /** Display artist of the track. */
    val artist:String
)

/** Current playback information. */
@AppFunctionSerializable(isDescribedByKDoc=true)
data class AssistantPlayback(
    /** Currently selected track. */
    val track:AssistantTrack,
    /** Whether the session is actively playing. */
    val playing:Boolean,
    /** Playback position in milliseconds. */
    val positionMs:Long
)

@RequiresApi(36)
@AppFunctionServiceEntryPoint(serviceName="VesperAppFunctionService",appFunctionXmlFileName="vesper_app_functions")
abstract class BaseVesperAppFunctionService:AppFunctionService() {
    private suspend fun <T> usePlayer(action:(Player)->T):T=withContext(Dispatchers.Main.immediate) {
        if(!AssistantAccess.enabled(applicationContext))
            throw AppFunctionDeniedException("Enable AI playback access in Vesper Settings first.")
        val player=PlaybackFunctionBridge.player
            ?: throw AppFunctionElementNotFoundException("Open Vesper and select music first.")
        val current=player.currentMediaItem
            ?: throw AppFunctionElementNotFoundException("No track is selected in Vesper.")
        val scope=playbackScope(applicationContext)
        if(current.mediaId.startsWith("yt-track-") && current.mediaMetadata.extras?.getString("vesper.scope")!=scope)
            throw AppFunctionDeniedException("The playback account changed. Select music in Vesper again.")
        try { action(player) }
        catch(e:CancellationException){throw e}
        catch(e:AppFunctionException){throw e}
        catch(e:Exception){throw AppFunctionAppUnknownException("Vesper could not complete the playback request.")}
    }
    private fun Player.requireCommand(command:Int) {
        if(!isCommandAvailable(command))throw AppFunctionNotSupportedException("This playback command is unavailable.")
    }
    private fun track(item:androidx.media3.common.MediaItem)=AssistantTrack(
        item.mediaMetadata.title?.toString().orEmpty().take(300),
        item.mediaMetadata.artist?.toString().orEmpty().take(300))

    /** Read the currently selected song, artist, playback position and playing status from Vesper.
     * @return Current track and playback status. */
    @AppFunctionDeclaration(isEnabled=false,isDescribedByKDoc=true)
    suspend fun getNowPlaying():AssistantPlayback=usePlayer {
        AssistantPlayback(track(checkNotNull(it.currentMediaItem)),it.isPlaying,it.currentPosition.coerceAtLeast(0))
    }

    /** List the selected song and up to 19 upcoming songs in stored queue order.
     * @return Song titles and artists only. Shuffle may change actual playback order. */
    @AppFunctionDeclaration(isEnabled=false,isDescribedByKDoc=true)
    suspend fun getQueue():List<AssistantTrack> = usePlayer { player ->
        val scope=playbackScope(applicationContext)
        assistantQueueRange(player.currentMediaItemIndex,player.mediaItemCount)
            .map(player::getMediaItemAt)
            .filter { !it.mediaId.startsWith("yt-track-") || it.mediaMetadata.extras?.getString("vesper.scope")==scope }
            .map(::track)
    }

    /** Resume the selected song in Vesper. Does not search for or select new music.
     * @return Acknowledgement that resume was requested. */
    @AppFunctionDeclaration(isEnabled=false,isDescribedByKDoc=true)
    suspend fun resumePlayback():String=usePlayer {
        it.requireCommand(Player.COMMAND_PLAY_PAUSE);it.play();"Resume requested."
    }

    /** Pause Vesper playback without clearing the queue.
     * @return Acknowledgement that pause was requested. */
    @AppFunctionDeclaration(isEnabled=false,isDescribedByKDoc=true)
    suspend fun pausePlayback():String=usePlayer {
        it.requireCommand(Player.COMMAND_PLAY_PAUSE);it.pause();"Pause requested."
    }

    /** Move to the next song in Vesper's playback order, preserving playing or paused state.
     * @return Acknowledgement that the next song was requested. */
    @AppFunctionDeclaration(isEnabled=false,isDescribedByKDoc=true)
    suspend fun nextTrack():String=usePlayer {
        it.requireCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        if(!it.hasNextMediaItem())throw AppFunctionElementNotFoundException("There is no next song.")
        it.seekToNextMediaItem();"Next song requested."
    }

    /** Move to the previous song in Vesper's playback order, preserving playing or paused state.
     * @return Acknowledgement that the previous song was requested. */
    @AppFunctionDeclaration(isEnabled=false,isDescribedByKDoc=true)
    suspend fun previousTrack():String=usePlayer {
        it.requireCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        if(!it.hasPreviousMediaItem())throw AppFunctionElementNotFoundException("There is no previous song.")
        it.seekToPreviousMediaItem();"Previous song requested."
    }
}

@RequiresApi(36)
internal object AppFunctionAvailability {
    private val ids=listOf("getNowPlaying","getQueue","resumePlayback","pausePlayback","nextTrack","previousTrack")
        .map { "vesper.appfunctions.BaseVesperAppFunctionService#"+it }
    fun supported(context:Context)=AppFunctionManager.getInstance(context)!=null
    suspend fun synchronize(context:Context):Boolean {
        val manager=AppFunctionManager.getInstance(context) ?: return false
        val state=if(AssistantAccess.enabled(context))AppFunctionManager.APP_FUNCTION_STATE_ENABLED
            else AppFunctionManager.APP_FUNCTION_STATE_DISABLED
        var success=true
        for(id in ids) {
            try { manager.setAppFunctionEnabled(id,state) }
            catch(e:CancellationException){throw e}
            catch(e:Exception){success=false}
        }
        return success
    }
}
