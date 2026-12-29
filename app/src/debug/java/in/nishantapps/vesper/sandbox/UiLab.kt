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
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import `in`.nishantapps.vesper.core.state.RoomModel

class UiLab : ComponentActivity() {
    private val room by viewModels<RoomModel>()
    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= 30) {
            room.setUiVisible(true)
            room.refreshDeviceMusicAccess()
        }
    }
    override fun onStop() {
        if (Build.VERSION.SDK_INT >= 30) room.setUiVisible(false)
        super.onStop()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < 30) {
            setContentView(TextView(this).apply { text = "UI Lab requires Android 11+" })
            return
        }
        room.connectPlayback()
        room.startSecondaryInitialization()
        val panel = Preview(this, room)
        setContentView(panel)
    }
}

@RequiresApi(30)
@Suppress("DEPRECATION")
private class Preview(private val activity: ComponentActivity, private val room: RoomModel) : LinearLayout(activity),
    ServiceConnection {
    private val status = TextView(activity).apply {
        setPadding(32, 12, 32, 12)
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
            LaunchedEffect(room.playing, room.currentRecord != null) { update() }
            frame.value?.let { snapshot ->
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.drawWithContent {
                    drawContent()
                    if (lastDrawn != snapshot.name) {
                        lastDrawn = snapshot.name
                        android.util.Log.i("UiLab", "Compose frame from isolated UID $workerUid INTERNET denied pack=$lastDrawn")
                    }
                }) {
                    PackScreens(snapshot, room)
                }
            }
        }
    }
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
                val tabs = b.getStringArrayList("tabs").orEmpty()
                val home = b.getStringArrayList("home").orEmpty()
                val library = b.getStringArrayList("library").orEmpty()
                fun List<String>.matches(vararg keys: String) = size == keys.size && containsAll(keys.toList())
                if (!tabs.matches("Home","Search","Player","Lyrics","Library") ||
                    !home.matches("Recent","Mixes","Discover") ||
                    !library.matches("Liked","Playlists","Downloads","Device") ||
                    !(rows.matches("title","artist","artwork","timeline","transport","actions") ||
                      rows.matches("title","artist","vinyl","timeline","transport","actions"))) {
                    status.text = "Unsupported layout"
                    return@Handler true
                }
                val trees = try {
                    vesper.pack.TreeCodec.decode(b.getIntArray("playerTree"), true) to
                        vesper.pack.TreeCodec.decode(b.getIntArray("pageTree"), false)
                } catch (_: IllegalArgumentException) {
                    status.text = "Invalid pack layout"
                    return@Handler true
                }
                val layout = Layout(b.getInt("bg") or 0xFF000000.toInt(),
                    b.getInt("fg") or 0xFF000000.toInt(), b.getInt("accent") or 0xFF000000.toInt(),
                    b.getInt("size").coerceIn(18,48), b.getBoolean("center"), rows,
                    tabs, home, library, b.getInt("columns").coerceIn(1,2),
                    b.getInt("corner").coerceIn(0,32), b.getInt("transition").coerceIn(0,600),
                    b.getInt("rotation").let { if (it == 0) 0 else it.coerceIn(6000,60000) }, trees.first, trees.second)
                frame.value = NowPlaying(name, layout)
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
        setOnApplyWindowInsetsListener { _, insets ->
            val pad = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            setPadding(pad.left, pad.top, pad.right, pad.bottom)
            insets
        }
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
        send(Message.obtain(null, kind, if (room.playing) 1 else 0,
            if (room.currentRecord != null) 1 else 0).apply {
            data = Bundle().apply {
                putString("name", name)
                if (archive != null) putByteArray("archive", archive)
            }
        })
    }


    override fun onDetachedFromWindow() {
        loading?.cancel()
        if (bound) activity.unbindService(this)
        bound = false
        verified = false
        remote = null
        super.onDetachedFromWindow()
    }
}
