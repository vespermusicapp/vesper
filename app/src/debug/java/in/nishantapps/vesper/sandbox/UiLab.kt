package `in`.nishantapps.vesper.sandbox

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import android.content.*
import android.os.*
import android.view.*
import android.widget.*
import androidx.annotation.RequiresApi
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import `in`.nishantapps.vesper.playback.PlaybackService

class UiLab : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT < 30) {
            setContentView(TextView(this).apply { text = "UI Lab requires Android 11+" })
            return
        }
        val panel = Preview(this)
        setContentView(panel)
    }
}

@RequiresApi(30)
@Suppress("DEPRECATION")
private class Preview(private val activity: ComponentActivity) : LinearLayout(activity),
    ServiceConnection, Player.Listener {
    private val status = TextView(activity).apply {
        setPadding(32, 64, 32, 32)
        text = "Checking isolated worker…"
    }
    private val frame = mutableStateOf<NowPlaying?>(null)
    private var workerUid = -1
    private var drawn = false
    private val view = ComposeView(activity).apply {
        setContent {
            frame.value?.let { snapshot ->
                SamplePlayer(snapshot) {
                    if (verified && hasWindowFocus()) player?.let {
                        if (it.isPlaying) it.pause() else it.play()
                    }
                }
            }
        }
    }
    private val session = MediaController.Builder(activity,
        SessionToken(activity, ComponentName(activity, PlaybackService::class.java))).buildAsync()
    private var player: MediaController? = null
    private var remote: Messenger? = null
    private var bound = false
    private var verified = false
    private val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (!bound || (verified && msg.sendingUid != workerUid)) return@Handler true
        when (msg.what) {
            PROBE -> {
                verified = msg.sendingUid == msg.arg1 && msg.arg1 != Process.myUid()
                if (verified) {
                    status.text = "Isolated UID " + msg.arg1 + " · INTERNET denied"
                    workerUid = msg.sendingUid
                    update()
                }
            }
            FRAME -> if (verified) {
                val snapshot = NowPlaying(
                    msg.data.getString("headline").orEmpty().take(256),
                    msg.data.getString("subtitle").orEmpty().take(256),
                    player?.isPlaying == true,
                    player?.currentMediaItem != null,
                    msg.data.getInt("accent") or 0xFF000000.toInt()
                )
                if (!drawn) {
                    drawn = true
                    view.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                        private var logged = false
                        override fun onDraw() {
                            if (!logged) android.util.Log.i("UiLab", "Compose frame from isolated UID " + workerUid + " INTERNET denied")
                            logged = true
                        }
                    })
                }
                frame.value = snapshot
            }
            FAILED -> status.text = "Worker failed · see UiWorker logs"
        }
        true
    })

    init {
        orientation = VERTICAL
        addView(status)
        addView(view, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        bound = activity.bindService(Intent(activity, UiWorker::class.java), this, Context.BIND_AUTO_CREATE)
        if (!bound) status.text = "Worker unavailable"
        session.addListener({
            if (bound) {
                player = runCatching { session.get() }.getOrNull()
                player?.addListener(this)
                update()
            }
        }, activity.mainExecutor)
    }

    private fun send(message: Message) {
        message.replyTo = reply
        try { remote?.send(message) } catch (_: RemoteException) { disconnected() }
    }

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        remote = Messenger(service)
        send(Message.obtain(null, PROBE))
    }

    private fun disconnected() {
        remote = null
        verified = false
        frame.value = null
        status.text = "Worker disconnected"
    }

    override fun onServiceDisconnected(name: ComponentName) = disconnected()

    private fun update() {
        if (!verified) return
        val p = player
        send(Message.obtain(null, UPDATE, if (p?.isPlaying == true) 1 else 0, 0).apply {
            data = Bundle().apply {
                putString("title", p?.mediaMetadata?.title?.toString()?.take(256))
                putString("artist", p?.mediaMetadata?.artist?.toString()?.take(256))
            }
        })
    }

    override fun onEvents(player: Player, events: Player.Events) = update()

    override fun onDetachedFromWindow() {
        if (bound) activity.unbindService(this)
        bound = false
        verified = false
        remote = null
        player?.removeListener(this)
        MediaController.releaseFuture(session)
        super.onDetachedFromWindow()
    }
}
