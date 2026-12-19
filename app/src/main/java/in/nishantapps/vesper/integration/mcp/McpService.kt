package `in`.nishantapps.vesper.integration.mcp

import android.app.*
import android.content.ComponentName
import android.content.Intent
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

class McpService : Service() {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connection get() = (application as VesperApplication).mcp
    private val notifications get() = getSystemService(NotificationManager::class.java)!!
    private val channel = "mcp_session"
    private val notificationId = 7104
    private val controller by lazy {
        MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .buildAsync()
    }
    private var attached = false

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "disconnect" || !connection.active) {
            connection.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        notifications.createNotificationChannel(NotificationChannel(channel, "MCP Connect",
            NotificationManager.IMPORTANCE_LOW))
        try {
            startForeground(notificationId, notification("Connecting…"))
            attached = true
            controller.addListener({
                if (attached && runCatching { controller.get() }.isFailure)
                    connection.disconnect("Playback service unavailable")
            }, ContextCompat.getMainExecutor(this))
            connection.start(this)
        } catch (_: RuntimeException) {
            connection.disconnect("Could not start background MCP")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, McpService::class.java)
            .setAction("disconnect"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_vesper)
            .setContentTitle("Vesper MCP Connect").setContentText(message)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Disconnect", stop).build()).build()
    }

    @android.annotation.SuppressLint("MissingPermission")
    internal fun showStatus(message: String) {
        if (attached && notifications.areNotificationsEnabled()) notifications.notify(notificationId, notification(message))
    }

    internal fun execute(tool: String): String {
        check(controller.isDone)
        val player = controller.get()
        check(player.isConnected)
        val track = checkNotNull(player.currentMediaItem).mediaMetadata
        val index = player.currentMediaItemIndex
        when (tool) {
            "now_playing" -> return JSONObject().put("title", track.title?.toString().orEmpty())
                .put("artist", track.artist?.toString().orEmpty()).put("playing", player.isPlaying)
                .put("positionMs", player.currentPosition.coerceAtLeast(0L))
                .put("durationMs", player.duration.takeIf { it >= 0 } ?: JSONObject.NULL).toString()
            "up_next" -> {
                val upcoming = JSONArray()
                for (i in index + 1 until minOf(index + 21, player.mediaItemCount)) {
                    val item = player.getMediaItemAt(i).mediaMetadata
                    upcoming.put(JSONObject().put("title", item.title?.toString().orEmpty())
                        .put("artist", item.artist?.toString().orEmpty()))
                }
                return JSONObject().put("tracks", upcoming)
                    .put("hasMore", player.mediaItemCount - index - 1 > 20).toString()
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

    override fun onDestroy() {
        if (attached) {
            attached = false
            MediaController.releaseFuture(controller)
        }
        scope.cancel()
        connection.stopped(this)
        super.onDestroy()
    }
}
