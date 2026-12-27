package `in`.nishantapps.vesper.playback.cast

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Ordinary builds have system routing and official provider handoff, without the Cast SDK. */
internal object GoogleCastPlayback {
    private val mutable = MutableStateFlow(GoogleCastState())
    val state = mutable.asStateFlow()
    private var player: Player? = null
    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()
    }
    private fun refresh() {
        mutable.value = GoogleCastState(youtubeVideoId = youtubeVideoIdForCast(player?.currentMediaItem?.mediaId))
    }
    fun attach(context: Context, localPlayer: Player) {
        player?.removeListener(listener)
        player = localPlayer
        localPlayer.addListener(listener)
        refresh()
    }
    fun detach() {
        player?.removeListener(listener)
        player = null
        refresh()
    }
    fun startDiscovery(context: Context) = refresh()
    fun stopDiscovery() = Unit
    fun connect(route: CastDeviceOption) = Unit
    fun castCurrent() = Unit
    fun togglePlayback() = Unit
    fun seek(position: Long) = Unit
    fun disconnect() = Unit
    fun openYouTubeMusic(context: Context): Boolean {
        val id = youtubeVideoIdForCast(player?.currentMediaItem?.mediaId) ?: return false
        val official = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/watch?v=$id"))
        val native = Intent(official).setPackage("com.google.android.apps.youtube.music")
        val opened = runCatching { context.startActivity(native) }.isSuccess ||
            runCatching { context.startActivity(official) }.isSuccess
        if (opened) player?.pause()
        else mutable.value = mutable.value.copy(message = "handoff")
        return opened
    }
}
