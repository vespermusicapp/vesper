package `in`.nishantapps.vesper.integration.discord

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Player
import `in`.nishantapps.vesper.BuildConfig
import java.lang.ref.WeakReference
import kotlin.math.abs

internal object DiscordPresencePreferences {
    const val KEY = "enabled"
    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences("discord_presence", Context.MODE_PRIVATE)
}

/** SDK is not present in ordinary builds. Initialization is deferred until explicit opt-in. */
internal object DiscordNative {
    private var activity = WeakReference<Activity>(null)
    private var loaded = false
    private var initialized = false
    private var initializedActivity = WeakReference<Activity>(null)

    fun attach(activity: Activity) { this.activity = WeakReference(activity) }
    fun detach(activity: Activity) {
        if (this.activity.get() === activity) this.activity.clear()
    }

    fun start(): Boolean {
        if (!BuildConfig.DISCORD_PRESENCE_AVAILABLE) return false
        val current = activity.get()?.takeUnless { it.isDestroyed || it.isFinishing }
        if (current == null && !initialized) return false
        return safely(false) {
            if (!loaded) {
                System.loadLibrary("vesper_discord_presence")
                loaded = true
            }
            if (current != null && initializedActivity.get() !== current) {
                val init = Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                init.getMethod("setEngineActivity", Activity::class.java).invoke(null, current)
                initializedActivity = WeakReference(current)
                initialized = true
            }
            nativeStart(BuildConfig.DISCORD_APPLICATION_ID)
        }
    }
    fun safelyClear() { if (loaded) safely(false) { nativeClear(); true } }
    fun safelyClose() { if (loaded) safely(false) { nativeClose(); true } }
    fun pump(): Int = if (loaded) safely(-1) { nativePump() } else -1
    fun publish(payload: PresencePayload): Boolean = safely(false) {
        nativePublish(payload.title.toByteArray(Charsets.UTF_8), payload.artist.toByteArray(Charsets.UTF_8),
            payload.startMs, payload.endMs)
    }
    private inline fun <T> safely(fallback: T, block: () -> T): T = try {
        block()
    } catch (_: Exception) {
        fallback
    } catch (_: LinkageError) {
        fallback
    }
    private external fun nativeStart(appId: String): Boolean
    private external fun nativePublish(title: ByteArray, artist: ByteArray, start: Long, end: Long): Boolean
    private external fun nativeClear()
    private external fun nativePump(): Int
    private external fun nativeClose()
}

/** Runs on the primary Media3 player's main looper and lives with the playback service. */
internal class DiscordPresenceManager(context: Context, private val player: Player) : Player.Listener, AutoCloseable {
    private val prefs = DiscordPresencePreferences.get(context)
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var closed = false
    private var last: PresencePayload? = null
    private var lastUpdate = -3_000L
    private var nextRetry = 0L
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == DiscordPresencePreferences.KEY || key == null) handler.post {
            nextRetry = 0
            refresh()
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (closed) return
            if (active && DiscordNative.pump() < 0) {
                last = null
                nextRetry = SystemClock.elapsedRealtime() + 30_000
            }
            refresh()
        }
    }

    init {
        if (BuildConfig.DISCORD_PRESENCE_AVAILABLE) {
            prefs.registerOnSharedPreferenceChangeListener(listener)
            player.addListener(this)
            refresh()
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        refresh()
    }

    private fun refresh() {
        if (closed || !BuildConfig.DISCORD_PRESENCE_AVAILABLE) return
        handler.removeCallbacks(tick)
        if (!prefs.getBoolean(DiscordPresencePreferences.KEY, false) || !player.isPlaying) {
            if (active) {
                DiscordNative.safelyClear()
                DiscordNative.safelyClose()
                active = false
            }
            last = null
            nextRetry = 0
            return
        }
        val now = SystemClock.elapsedRealtime()
        val metadata = player.mediaMetadata
        val payload = PresencePayload.create(metadata.title?.toString(), metadata.artist?.toString(),
            player.currentPosition, player.duration, player.playbackParameters.speed, System.currentTimeMillis())
        if (payload == null) {
            if (active) {
                DiscordNative.safelyClear()
                DiscordNative.safelyClose()
                active = false
            }
            last = null
            return
        }
        if (!active && now >= nextRetry) {
            active = DiscordNative.start()
            if (!active) nextRetry = now + 30_000
        }
        if (active && now >= nextRetry) {
            val previous = last
            val changed = previous == null || previous.title != payload.title ||
                previous.artist != payload.artist || abs(previous.startMs - payload.startMs) > 1500 ||
                abs(previous.endMs - payload.endMs) > 1500
            // Bound rapid skips/seeks; do not send periodic position updates.
            if ((changed || now - lastUpdate >= 60_000) && now - lastUpdate >= 3_000) {
                if (DiscordNative.publish(payload)) {
                    last = payload
                    lastUpdate = now
                } else {
                    last = null
                    nextRetry = now + 30_000
                }
            }
        }
        handler.postDelayed(tick, if (active) 500 else 3000)
    }

    override fun close() {
        closed = true
        handler.removeCallbacksAndMessages(null)
        if (BuildConfig.DISCORD_PRESENCE_AVAILABLE) {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            player.removeListener(this)
        }
        if (active) {
            DiscordNative.safelyClear()
            DiscordNative.safelyClose()
        }
        active = false
        last = null
    }
}
