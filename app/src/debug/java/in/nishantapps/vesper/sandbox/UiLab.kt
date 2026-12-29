package `in`.nishantapps.vesper.sandbox

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import android.content.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import vesper.pack.Layout
import androidx.compose.ui.draw.drawWithContent
import android.os.*
import android.view.*
import android.widget.*
import androidx.annotation.RequiresApi
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import `in`.nishantapps.vesper.playback.PlaybackService

class UiLab : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    private val preferences = activity.getSharedPreferences("ui-lab", Context.MODE_PRIVATE)
    private var selected: String? = null
    private var loading: Job? = null
    private var lastDrawn = ""
    private val view = ComposeView(activity).apply {
        setContent {
            frame.value?.let { snapshot ->
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.drawWithContent {
                    drawContent()
                    if (lastDrawn != snapshot.name) {
                        lastDrawn = snapshot.name
                        android.util.Log.i("UiLab", "Compose frame from isolated UID $workerUid INTERNET denied pack=$lastDrawn")
                    }
                }) {
                    SamplePlayer(snapshot, player) { action ->
                        if (verified && hasWindowFocus()) player?.let(action)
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
                    val requested = activity.intent.getStringExtra("pack")
                        ?: preferences.getString("active", null)
                    if (requested != null && requested in catalog) choose(requested)
                    else status.text = "Choose a UI pack to download"
                }
            }
            FRAME -> if (verified) {
                val b = msg.data
                val name = b.getString("name") ?: return@Handler true
                if (name != selected) return@Handler true
                val rows = b.getStringArrayList("rows").orEmpty()
                val allowed = setOf("title","artist","vinyl","bars","transport","timeline")
                if (rows.size !in 1..6 || rows.distinct().size != rows.size ||
                    !allowed.containsAll(rows) || "transport" !in rows) {
                    status.text = "Unsupported layout"
                    return@Handler true
                }
                val layout = Layout(b.getInt("bg") or 0xFF000000.toInt(),
                    b.getInt("fg") or 0xFF000000.toInt(), b.getInt("accent") or 0xFF000000.toInt(),
                    b.getInt("size").coerceIn(18,48), b.getBoolean("center"), rows)
                val p = player
                frame.value = NowPlaying(name, layout,
                    p?.mediaMetadata?.title?.toString()?.take(256) ?: "Start a song in Vesper",
                    p?.mediaMetadata?.artist?.toString()?.take(256) ?: "UI Lab · $name",
                    p?.isPlaying == true, p?.currentMediaItem != null)
                status.text = "$name  ·  Isolated UID $workerUid  ·  INTERNET denied"
                if (preferences.getString("active", null) != name)
                    preferences.edit().putString("active", name).apply()
            }
            FAILED -> status.text = "Pack rejected. Choose another pack."
        }
        true
    })

    init {
        orientation = VERTICAL
        addView(status)
        val picker = LinearLayout(activity)
        catalog.keys.forEach { name ->
            picker.addView(Button(activity).apply {
                text = name
                setOnClickListener { choose(name) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(picker)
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

    private fun choose(name: String) {
        if (!verified || name !in catalog) return
        loading?.cancel()
        status.text = "Loading $name…"
        loading = activity.lifecycleScope.launch {
            try {
                val archive = withContext(Dispatchers.IO) { loadPack(activity.applicationContext, name) }
                if (!bound || !verified) return@launch
                selected = name
                update(archive)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.text = "Could not load $name. Check connection and retry."
                android.util.Log.w("UiLab", "Pack download or verification failed", e)
            }
        }
    }

    private fun update(archive: ByteArray? = null) {
        if (!verified) return
        val name = selected ?: return
        val kind = if (archive == null) UPDATE else INSTALL
        send(Message.obtain(null, kind, if (player?.isPlaying == true) 1 else 0,
            if (player?.currentMediaItem != null) 1 else 0).apply {
            data = Bundle().apply {
                putString("name", name)
                if (archive != null) putByteArray("archive", archive)
            }
        })
    }

    override fun onEvents(player: Player, events: Player.Events) = update()

    override fun onDetachedFromWindow() {
        loading?.cancel()
        if (bound) activity.unbindService(this)
        bound = false
        verified = false
        remote = null
        player?.removeListener(this)
        MediaController.releaseFuture(session)
        super.onDetachedFromWindow()
    }
}
