package `in`.nishantapps.vesper.integration.discord

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import `in`.nishantapps.vesper.BuildConfig
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object DiscordPresencePreferences {
    const val KEY = "oauth_enabled"
    const val ARTIST = "show_artist"
    const val PROGRESS = "show_progress"
    const val ARTWORK = "show_public_album_art"
    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences("discord_presence", Context.MODE_PRIVATE)
}

/** SDK is not present in ordinary builds. Initialization is deferred until explicit opt-in. */
internal object DiscordNative {
    private const val TAG = "VesperDiscord"
    private var activity = WeakReference<Activity>(null)
    private var loaded = false
    private var initialized = false
    private var initializedActivity = WeakReference<Activity>(null)

    private var appContext: Context? = null
    private var sessionStore: DiscordSessionStore? = null
    private var retryDelay = 15_000L
    private var restorationAttempted = false
    private val retry = Runnable { restore() }
    private val _username = MutableStateFlow("")
    val username = _username.asStateFlow()
    private val _avatar = MutableStateFlow<String?>(null)
    val avatar = _avatar.asStateFlow()
    private val _saved = MutableStateFlow(false)
    val saved = _saved.asStateFlow()

    fun attach(activity: Activity) {
        this.activity = WeakReference(activity)
        if (!BuildConfig.DISCORD_PRESENCE_AVAILABLE) return
        appContext = activity.applicationContext
        if (sessionStore == null) sessionStore = DiscordSessionStore(activity.applicationContext)
        if (!restorationAttempted) {
            restorationAttempted = true
            _saved.value = sessionStore?.exists() == true
            if (_saved.value) handler.postDelayed(retry,1500)
        }
    }
    fun detach(activity: Activity) {
        if (this.activity.get() === activity) this.activity.clear()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val _status = MutableStateFlow(0)
    val status = _status.asStateFlow()
    private val _delivery = MutableStateFlow(0)
    val delivery = _delivery.asStateFlow()
    private var deadline = 0L
    private val callbacks = object : Runnable {
        override fun run() {
            if (!_status.value.let { it in 1..3 }) return
            val result = safely(-1) { nativePump() }
            val next = safely(4) { nativeAuthStatus() }
            safely<ByteArray?>(null) { nativeTakeRefreshToken() }?.let { token ->
                try {
                    _saved.value = sessionStore?.write(token) == true
                    if (!_saved.value) {
                        sessionStore?.clear()
                        Log.w(TAG, "oauth_secure_storage_failed")
                    }
                } finally { token.fill(0) }
            }
            if (result != 0) _delivery.value = result
            if (next != _status.value) Log.i(TAG, "auth_state=$next")
            if (next == 5) {
                Log.w(TAG, "oauth_reauthorization_required")
                clearSaved()
                appContext?.let { DiscordPresencePreferences.get(it).edit().putBoolean(DiscordPresencePreferences.KEY,false).apply() }
                stop(4)
                return
            }
            if (next == 4 || (next != 3 && SystemClock.elapsedRealtime() >= deadline)) {
                Log.w(TAG, if (next == 4) "auth_session_failed" else "auth_session_timeout")
                stop(4)
                if (sessionStore?.exists() == true) scheduleRetry()
                return
            }
            if (next == 3) {
                deadline = SystemClock.elapsedRealtime() + 120_000
                retryDelay = 15_000L
                if (_username.value.isEmpty()) _username.value = safely<ByteArray?>(null) { nativeUsername() }?.toString(Charsets.UTF_8).orEmpty()
                if (_avatar.value == null) _avatar.value = safeDiscordAvatar(safely<ByteArray?>(null) { nativeAvatar() }?.toString(Charsets.UTF_8))
            }
            _status.value = next
            handler.postDelayed(this, 250)
        }
    }

    fun connect() {
        stop()
        clearSaved()
        retryDelay = 15_000L
        Log.i(TAG, "connect_requested")
        _status.value = 1
        deadline = SystemClock.elapsedRealtime() + 180_000
        if (start(null)) handler.post(callbacks) else { Log.w(TAG, "sdk_init_failed"); stop(4) }
    }
    fun disconnect() {
        Log.i(TAG, "disconnect_requested")
        stop()
        clearSaved()
        appContext?.let { DiscordPresencePreferences.get(it).edit().putBoolean(DiscordPresencePreferences.KEY,false).apply() }
    }
    private fun clearSaved() { sessionStore?.clear(); _saved.value = false }
    private fun stop(status: Int = 0) {
        handler.removeCallbacks(callbacks)
        handler.removeCallbacks(retry)
        if (loaded) safely(false) { nativeClose(); true }
        _delivery.value = 0
        _username.value = ""
        _avatar.value = null
        _status.value = status
    }
    private fun online(): Boolean = runCatching {
        val cm = appContext?.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
    private fun scheduleRetry() {
        handler.removeCallbacks(retry)
        handler.postDelayed(retry,retryDelay)
        retryDelay = (retryDelay * 2).coerceAtMost(120_000L)
    }
    private fun restore() {
        if (_status.value in 1..3 || sessionStore?.exists() != true) return
        if (!online()) { scheduleRetry(); return }
        val token = sessionStore?.read()
        if (token == null) { clearSaved(); appContext?.let { DiscordPresencePreferences.get(it).edit().putBoolean(DiscordPresencePreferences.KEY,false).apply() }; stop(4); return }
        Log.i(TAG, "oauth_restore_start")
        _status.value = 2
        deadline = SystemClock.elapsedRealtime() + 90_000
        val started = try { start(token) } finally { token.fill(0) }
        if (started) handler.post(callbacks) else { stop(4); scheduleRetry() }
    }
    private fun start(refresh: ByteArray?): Boolean {
        if (!BuildConfig.DISCORD_PRESENCE_AVAILABLE) { Log.w(TAG, "sdk_not_available"); return false }
        val current = activity.get()?.takeUnless { it.isDestroyed || it.isFinishing }
        if (current == null && !initialized) { Log.w(TAG, "sdk_missing_activity"); return false }
        return safely(false) {
            if (!loaded) {
                System.loadLibrary("vesper_discord_presence")
                loaded = true
                Log.i(TAG, "native_library_loaded")
            }
            if (current != null && initializedActivity.get() !== current) {
                val init = Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                init.getMethod("setEngineActivity", Activity::class.java).invoke(null, current)
                initializedActivity = WeakReference(current)
                initialized = true
                Log.i(TAG, "sdk_engine_activity_initialized")
            }
            nativeStart(BuildConfig.DISCORD_APPLICATION_ID, refresh)
        }
    }
    fun safelyClear() {
        _delivery.value = 0
        if (loaded) safely(false) { nativeClear(); true }
    }
    fun publish(payload: PresencePayload): Boolean = safely(false) {
        if (_status.value != 3) return false
        _delivery.value = 0
        nativePublish(payload.title.toByteArray(Charsets.UTF_8), payload.artist.toByteArray(Charsets.UTF_8),
            payload.startMs, payload.endMs, payload.artwork.toByteArray(Charsets.UTF_8))
    }
    private inline fun <T> safely(fallback: T, block: () -> T): T = try {
        block()
    } catch (error: Exception) {
        Log.w(TAG, "sdk_bridge_exception type=${error.javaClass.simpleName}")
        fallback
    } catch (error: LinkageError) {
        Log.w(TAG, "sdk_bridge_linkage_error type=${error.javaClass.simpleName}")
        fallback
    }
    private external fun nativeStart(appId: String, refresh: ByteArray?): Boolean
    private external fun nativeTakeRefreshToken(): ByteArray?
    private external fun nativeUsername(): ByteArray?
    private external fun nativeAvatar(): ByteArray?
    private external fun nativePublish(title: ByteArray, artist: ByteArray, start: Long, end: Long, artwork: ByteArray): Boolean
    private external fun nativeClear()
    private external fun nativePump(): Int
    private external fun nativeAuthStatus(): Int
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
    private var rejectedArtwork: String? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in setOf(DiscordPresencePreferences.KEY,DiscordPresencePreferences.ARTIST,DiscordPresencePreferences.PROGRESS,DiscordPresencePreferences.ARTWORK)) handler.post {
            Log.i("VesperDiscord", "sharing_enabled=${prefs.getBoolean(DiscordPresencePreferences.KEY, false)}")
            nextRetry = 0
            rejectedArtwork = null
            refresh()
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (closed) return
            if (active && DiscordNative.delivery.value < 0 && last != null) {
                Log.w("VesperDiscord", "presence_retry_scheduled")
                val art=last?.artwork.orEmpty()
                if(art.isNotEmpty()) rejectedArtwork=art
                last = null
                nextRetry = SystemClock.elapsedRealtime() + if(art.isNotEmpty()) 3_000 else 30_000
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
                active = false
            }
            last = null
            nextRetry = 0
            return
        }
        val now = SystemClock.elapsedRealtime()
        val metadata = player.mediaMetadata
        val publicArt=if(prefs.getBoolean(DiscordPresencePreferences.ARTWORK,false)) publicDiscordArtwork(
            player.currentMediaItem?.mediaId,metadata.artworkUri?.toString()) else null
        if(publicArt!=rejectedArtwork) rejectedArtwork=null
        val payload = PresencePayload.create(metadata.title?.toString(), metadata.artist?.toString(),
            player.currentPosition, player.duration, player.playbackParameters.speed, System.currentTimeMillis())?.withOptions(
            prefs.getBoolean(DiscordPresencePreferences.ARTIST,true),prefs.getBoolean(DiscordPresencePreferences.PROGRESS,true),
            publicArt?.takeUnless { it==rejectedArtwork })
        if (payload == null) {
            if (active) {
                DiscordNative.safelyClear()
                active = false
            }
            last = null
            return
        }
        if (DiscordNative.status.value != 3) {
            active = false
            last = null
            handler.postDelayed(tick, 1000)
            return
        }
        active = true
        if (active && now >= nextRetry) {
            val previous = last
            val changed = previous == null || previous.title != payload.title ||
                previous.artist != payload.artist || previous.artwork != payload.artwork || abs(previous.startMs - payload.startMs) > 1500 ||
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
        }
        active = false
        last = null
    }
}
