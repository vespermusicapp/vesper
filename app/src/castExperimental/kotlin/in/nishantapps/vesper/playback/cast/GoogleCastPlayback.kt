package `in`.nishantapps.vesper.playback.cast

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Service-owned handoff of one device track. The local queue remains intact. */
internal object GoogleCastPlayback {
    private val handler = Handler(Looper.getMainLooper())
    private val mutable = MutableStateFlow(GoogleCastState())
    val state = mutable.asStateFlow()
    private var app: Context? = null
    private var player: Player? = null
    private var cast: CastContext? = null
    private var router: MediaRouter? = null
    private var scanning = false
    private var discoveryGeneration = 0
    private var initializing = false
    private var source: LocalCastSource? = null
    private var castUrl: String? = null
    private var remote: RemoteMediaClient? = null
    private var trackId: String? = null
    private var generation = 0
    private var lastPosition = 0L
    private var wasPlaying = false
    private var loading = false
    private var loadedAt = 0L
    private var message: String? = null

    private val callback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
    }
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (scanning || source != null || castUrl != null || loading) handler.postDelayed(this, 1000)
        }
    }
    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            if (trackId != null && trackId != mediaItem?.mediaId) clear(false, true)
            refresh()
        }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Resuming on the phone is an explicit return to local playback.
            if (playWhenReady && (source != null || castUrl != null) && !loading) clear(false, true)
        }
    }

    fun attach(context: Context, localPlayer: Player) {
        player?.removeListener(listener)
        app = context.applicationContext
        player = localPlayer
        localPlayer.addListener(listener)
    }

    fun detach() {
        clear(false, true)
        stopDiscovery()
        player?.removeListener(listener)
        player = null
        app = null
    }

    fun startDiscovery(context: Context) {
        if (scanning) return
        app = context.applicationContext
        message = null
        scanning = true
        initializing = true
        val request = ++discoveryGeneration
        refresh()
        fun failed() {
            if (request != discoveryGeneration) return
            initializing = false
            cast = null
            router = null
            refresh()
        }
        try {
            val executor = java.util.concurrent.Executor { work ->
                Thread(work, "vesper-cast-init").apply { isDaemon = true; start() }
            }
            CastContext.getSharedInstance(context.applicationContext, executor)
                .addOnSuccessListener { castContext ->
                    if (request == discoveryGeneration && scanning) {
                        runCatching {
                            val mediaRouter = MediaRouter.getInstance(context.applicationContext)
                            cast = castContext
                            router = mediaRouter
                            mediaRouter.addCallback(castContext.mergedSelector, callback,
                                MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
                            initializing = false
                            handler.removeCallbacks(tick)
                            handler.post(tick)
                        }.onFailure { failed() }
                    }
                }.addOnFailureListener { failed() }
        } catch (_: Exception) {
            failed()
        }
    }

    fun stopDiscovery() {
        if (scanning) router?.removeCallback(callback)
        scanning = false
        initializing = false
        discoveryGeneration++
        if (source == null && !loading) handler.removeCallbacks(tick)
    }

    private fun eligible(): Boolean {
        val item = player?.currentMediaItem ?: return false
        val uri = item.localConfiguration?.uri ?: return false
        // Streaming tracks hand the receiver a signed HTTPS URL; device files are shared over LAN.
        if (item.mediaId.startsWith("yt-track-") && uri.scheme == "vesper-yt" &&
            youtubeVideoIdForCast(item.mediaId) != null) return true
        return !item.mediaId.startsWith("yt-track-") &&
            item.mediaMetadata.extras?.getString("vesper.kind") == null &&
            uri.scheme == "content" && uri.authority == "media" && uri.pathSegments.contains("audio")
    }

    fun connect(route: CastDeviceOption) {
        message = null
        runCatching { requireNotNull(router?.routes?.firstOrNull { it.id == route.id }).select() }.onFailure { message = "connection"; refresh() }
    }

    fun openYouTubeMusic(context: Context): Boolean {
        val id = youtubeVideoIdForCast(player?.currentMediaItem?.mediaId) ?: return false
        val url = android.net.Uri.parse("https://music.youtube.com/watch?v=$id")
        val official = android.content.Intent(android.content.Intent.ACTION_VIEW, url)
        val native = android.content.Intent(official).setPackage("com.google.android.apps.youtube.music")
        val opened = runCatching { context.startActivity(native) }.isSuccess ||
            runCatching { context.startActivity(official) }.isSuccess
        if (opened) {
            // Do not stop local playback if Android failed to open the official service.
            player?.pause()
        } else {
            message = "handoff"
            refresh()
        }
        return opened
    }

    fun castCurrent() {
        val local = player ?: return
        val context = app ?: return
        val session = cast?.sessionManager?.currentCastSession?.takeIf { it.isConnected } ?: return
        val client = session.remoteMediaClient ?: return
        val item = local.currentMediaItem ?: return
        if (loading) return
        val uri = item.localConfiguration?.uri
        // A streaming track casts its own signed URL; device files go through LocalCastSource.
        val videoId = youtubeVideoIdForCast(item.mediaId)?.takeIf { uri?.scheme == "vesper-yt" }
        if (videoId == null) {
            if (!eligible() || source != null) return
        } else if (castUrl != null) return
        val request = ++generation
        trackId = item.mediaId
        loading = true
        handler.postDelayed({
            if (generation == request && loading) {
                clear(false, true)
                message = "load"
                refresh()
            }
        }, 20_000)
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000)
        message = null
        refresh()
        // Resolving the stream URL and opening the device file are not UI work.
        Thread({
            val prepared = runCatching {
                if (videoId != null)
                    StreamCastResolver.resolve(videoId)?.let { Triple(it.url, it.mimeType, null) }
                else uri?.let { LocalCastSource.open(context, it) }?.let { Triple(it.url, it.mime, it) }
            }.getOrNull()
            handler.post {
                if (request != generation || player?.currentMediaItem?.mediaId != item.mediaId ||
                    cast?.sessionManager?.currentCastSession !== session || !session.isConnected) {
                    prepared?.third?.close()
                    if (request == generation) clear(false, false)
                    return@post
                }
                if (prepared == null) {
                    loading = false; trackId = null
                    message = if (videoId != null) "sabr" else "source"
                    refresh(); return@post
                }
                val (url, mime, opened) = prepared
                source = opened
                // Streaming casts hand the receiver its own URL; no LAN source is kept open.
                castUrl = if (opened == null) url else null
                remote = client
                lastPosition = local.currentPosition.coerceAtLeast(0)
                wasPlaying = local.playWhenReady
                val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
                    item.mediaMetadata.title?.let { putString(MediaMetadata.KEY_TITLE, it.toString()) }
                    item.mediaMetadata.artist?.let { putString(MediaMetadata.KEY_ARTIST, it.toString()) }
                    item.mediaMetadata.artworkUri?.takeIf { it.scheme == "https" }?.let {
                        runCatching { addImage(com.google.android.gms.cast.images.WebImage(it)) }
                    }
                }
                val info = MediaInfo.Builder(url)
                    .setContentType(mime)
                    .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                    .setMetadata(metadata)
                    .apply { if (local.duration > 0) setStreamDuration(local.duration) }
                    .build()
                runCatching {
                    client.load(MediaLoadRequestData.Builder().setMediaInfo(info)
                        .setAutoplay(wasPlaying).setCurrentTime(lastPosition).build())
                        .setResultCallback { result ->
                            if (request == generation) {
                                if (result.status.isSuccess) {
                                    local.pause()
                                    loadedAt = android.os.SystemClock.elapsedRealtime()
                                    loading = false
                                    refresh()
                                } else {
                                    clear(false, true); message = "load"; refresh()
                                }
                            }
                        }
                }.onFailure { clear(false, true); message = "load"; refresh() }
            }
        }, "vesper-cast-open").apply { isDaemon = true; start() }
    }

    fun togglePlayback() {
        if ((source == null && castUrl == null) || loading) return
        val client = remote ?: return
        runCatching { if (client.isPlaying) client.pause() else client.play() }
    }

    fun seek(position: Long) {
        if ((source == null && castUrl == null) || loading) return
        runCatching { remote?.seek(MediaSeekOptions.Builder().setPosition(position.coerceAtLeast(0)).build()) }
    }

    fun disconnect() {
        clear(true, true)
        runCatching { cast?.sessionManager?.endCurrentSession(true) }
        refresh()
    }

    private fun clear(restore: Boolean, stopReceiver: Boolean) {
        generation++
        val old = source
        val id = trackId
        val client = remote
        val resume = (old != null || castUrl != null) && !loading && restore
        val position = lastPosition
        val play = wasPlaying
        source = null; castUrl = null; trackId = null; remote = null; loading = false
        if (old != null && stopReceiver) runCatching { client?.stop() }
        old?.close()
        if (resume && player?.currentMediaItem?.mediaId == id) {
            player?.seekTo(position)
            if (play) player?.play()
        }
    }

    private fun refresh() {
        val context = cast
        val session = context?.sessionManager?.currentCastSession?.takeIf { it.isConnected }
        val client = remote
        if ((source != null || castUrl != null) && !loading) {
            if (session == null || session.remoteMediaClient !== client) {
                clear(true, false)
            } else if (client != null) {
                if (client.playerState == MediaStatus.PLAYER_STATE_IDLE &&
                    android.os.SystemClock.elapsedRealtime() - loadedAt > 4000) {
                    val failed = client.mediaStatus?.idleReason == MediaStatus.IDLE_REASON_ERROR
                    clear(failed, false)
                    if (failed) message = "load"
                } else {
                    lastPosition = client.approximateStreamPosition.coerceAtLeast(0)
                    wasPlaying = client.isPlaying || client.isBuffering
                }
            }
        }
        val selector = context?.mergedSelector
        val routes = if (selector == null) emptyList() else router?.routes.orEmpty()
            .filter { !it.isDefault && it.isEnabled && it.matchesSelector(selector) }
            .map { CastDeviceOption(it.id, it.name) }
        mutable.value = GoogleCastState(
            available = context != null, initializing = initializing, devices = routes,
            connected = session?.castDevice?.friendlyName,
            eligible = eligible(), youtubeVideoId = youtubeVideoIdForCast(player?.currentMediaItem?.mediaId),
            loading = loading, casting = (source != null || castUrl != null) && !loading,
            playing = remote?.isPlaying == true,
            position = lastPosition, duration = remote?.streamDuration?.coerceAtLeast(0) ?: 0,
            message = message
        )
    }
}
