package `in`.nishantapps.vesper.integration.mcp

import android.app.*
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.provider.Settings
import vesper.mcp.Consent
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import `in`.nishantapps.vesper.MainActivity
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.VesperApplication
import `in`.nishantapps.vesper.playback.PlaybackService
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import vesper.mcp.McpToolError

class McpService : Service() {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connection get() = (application as VesperApplication).mcp
    private val notifications get() = getSystemService(NotificationManager::class.java)!!
    private val channel = "mcp_session"
    private val notificationId = 7104
    private val consentNotificationId = 7105
    private val consentChannel = "mcp_access_requests"
    private val controller by lazy {
        MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .buildAsync()
    }
    private var attached = false

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "disconnect" || !connection.active) {
            if (intent?.action == "disconnect") connection.disconnectByUser()
            else connection.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        notifications.createNotificationChannel(NotificationChannel(channel, "MCP background service",
            NotificationManager.IMPORTANCE_LOW))
        try {
            startForeground(notificationId, notification())
            attached = true
            controller.addListener({
                if (attached && runCatching { controller.get() }.isFailure)
                    connection.disconnect("Playback service unavailable")
            }, ContextCompat.getMainExecutor(this))
            connection.start(this)
        } catch (failure: RuntimeException) {
            Log.w("VesperMcp", "foreground_start_failed error=${failure.javaClass.simpleName}")
            connection.disconnect("Could not start background MCP")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, McpService::class.java)
            .setAction("disconnect"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_vesper)
            .setContentTitle("Vesper MCP").setContentText("Background service")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .addAction(Notification.Action.Builder(null, "Disconnect", stop).build())
            .apply {
                if (Build.VERSION.SDK_INT >= 31) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
                }
            }.build()
    }

    internal fun offerConsent(request: Consent?, appVisible: Boolean) {
        showConsentNotification(!appVisible && request != null)
        if (appVisible || request == null || !Settings.canDrawOverlays(this)) return
        if (getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false ||
            getSystemService(PowerManager::class.java)?.isInteractive != true) return
        runCatching {
            startActivity(Intent(this, McpConsentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(McpConsentActivity.REQUEST, request.number))
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    internal fun showConsentNotification(visible: Boolean) {
        if (!visible) {
            notifications.cancel(consentNotificationId)
            return
        }
        if (!attached || !notifications.areNotificationsEnabled()) return
        notifications.createNotificationChannel(NotificationChannel(
            consentChannel, "MCP access requests", NotificationManager.IMPORTANCE_HIGH
        ))
        val open = PendingIntent.getActivity(this, 2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(this, consentChannel).setSmallIcon(R.drawable.ic_vesper)
            .setContentTitle("MCP access request")
            .setContentText("Open Vesper to review the request.")
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setTimeoutAfter(120_000).build()
        notifications.notify(consentNotificationId, notice)
    }

    internal suspend fun execute(tool: String, args: JSONObject): String {
        if (tool !in playbackTools) {
            val library = connection.libraryTools ?: throw McpToolError("Open Vesper to use library and queue editing tools.", "library_unavailable")
            return library.execute(tool, args)
        }
        if (!controller.isDone) throw McpToolError("Playback is starting. Try again.")
        val player = controller.get()
        check(player.isConnected)
        val item = player.currentMediaItem ?: throw McpToolError("No track is loaded.")
        val track = item.mediaMetadata
        val index = player.currentMediaItemIndex
        when (tool) {
            "now_playing" -> return JSONObject().put("id", item.mediaId).put("title", track.title?.toString().orEmpty())
                .put("artist", track.artist?.toString().orEmpty()).put("playing", player.isPlaying)
                .put("positionMs", player.currentPosition.coerceAtLeast(0L))
                .put("durationMs", player.duration.takeIf { it >= 0 } ?: JSONObject.NULL).toString()
            "up_next" -> {
                val upcoming = JSONArray()
                for (i in index + 1 until minOf(index + 21, player.mediaItemCount)) {
                    val entry = player.getMediaItemAt(i)
                    upcoming.put(JSONObject().put("id", entry.mediaId)
                        .put("title", entry.mediaMetadata.title?.toString().orEmpty())
                        .put("artist", entry.mediaMetadata.artist?.toString().orEmpty()))
                }
                return JSONObject().put("tracks", upcoming)
                    .put("hasMore", player.mediaItemCount - index - 1 > 20).toString()
            }
            "seek" -> {
                val position = args.getLong("position_ms")
                if (player.duration <= 0 || position > player.duration || !player.isCurrentMediaItemSeekable)
                    throw McpToolError("That position is unavailable.")
                player.seekTo(position)
            }
            "pause" -> player.pause()
            "resume" -> {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }
            "next" -> {
                if (player.hasNextMediaItem()) player.seekToNextMediaItem() else player.seekTo(0, 0)
                if (player.playbackState == Player.STATE_IDLE) { player.prepare(); player.play() }
            }
            "previous" -> {
                if (player.currentPosition > 3000 || !player.hasPreviousMediaItem()) player.seekTo(0)
                else player.seekToPreviousMediaItem()
            }
            else -> error("Unknown playback action")
        }
        return "Requested $tool"
    }

    private companion object {
        val playbackTools = setOf("now_playing", "up_next", "pause", "resume", "seek", "next", "previous")
    }

    override fun onDestroy() {
        showConsentNotification(false)
        if (attached) {
            attached = false
            MediaController.releaseFuture(controller)
        }
        scope.cancel()
        connection.stopped(this)
        super.onDestroy()
    }
}
