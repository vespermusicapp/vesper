package `in`.nishantapps.vesper.sandbox

import android.content.*
import android.os.*
import vesper.pack.Layout
import vesper.pack.PackState
import vesper.sdk.Reply
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

private fun decodeLayout(b: Bundle): Layout? {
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
        return null
    }
    val trees = try {
        vesper.pack.TreeCodec.decode(b.getIntArray("playerTree"), true) to
            vesper.pack.TreeCodec.decode(b.getIntArray("pageTree"), false)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val layout = Layout(b.getInt("bg") or 0xFF000000.toInt(),
        b.getInt("fg") or 0xFF000000.toInt(), b.getInt("accent") or 0xFF000000.toInt(),
        b.getInt("size").coerceIn(18,48), b.getBoolean("center"), rows,
        tabs, home, library, b.getInt("columns").coerceIn(1,2),
        b.getInt("corner").coerceIn(0,32), b.getInt("transition").coerceIn(0,600),
        b.getInt("rotation").let { if (it == 0) 0 else it.coerceIn(6000,60000) }, trees.first, trees.second)
    return layout
}

/** One binding per activation. Dropped callbacks cannot update the next pack. */
internal class PackConnection(
    private val context: Context,
    private val name: String,
    private val archive: ByteArray,
    private val session: vesper.core.SessionHost.Session,
    private val onFrame: (NowPlaying) -> Unit,
    private val onError: () -> Unit
) : ServiceConnection, AutoCloseable {
    private var bound = false
    private var workerUid = -1
    private var remote: Messenger? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var state = PackState(false, false, false, false)
    val player get() = session.api.player
    private val reply = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (!bound) return@Handler true
        when (msg.what) {
            PROBE -> {
                if (workerUid != -1 || msg.sendingUid != msg.arg1 || msg.arg1 <= 0 ||
                    Process.isApplicationUid(msg.arg1)) {
                    fail()
                } else {
                    workerUid = msg.arg1
                    send(INSTALL)
                }
            }
            FRAME -> {
                if (workerUid <= 0 || msg.sendingUid != workerUid) return@Handler true
                val layout = runCatching {
                    require(msg.data.getString("name") == name)
                    decodeLayout(msg.data)
                }.getOrNull()
                if (layout == null) fail() else onFrame(NowPlaying(name, layout))
            }
            FAILED -> fail()
        }
        true
    })

    fun start() {
        bound = runCatching {
            context.bindService(Intent(context, UiWorker::class.java), this, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) {
            close()
            onError()
            return
        }
        scope.launch {
            val media = session.api.media
            media.nowPlaying.combine(media.downloads) { playback, counts ->
                val current = (playback as? Reply.Value)?.data
                PackState(current?.playing == true, current?.song != null, current?.buffering == true,
                    current?.ready == true, (counts as? Reply.Value)?.data?.active?.coerceIn(0, 10000))
            }.distinctUntilChanged().collect {
                state = it
                if (workerUid > 0) send(UPDATE)
            }
        }
    }

    private fun send(kind: Int) {
        val message = Message.obtain(null, kind, if (state.playing) 1 else 0, if (state.hasTrack) 1 else 0)
        message.replyTo = reply
        message.data = Bundle().apply {
            putString("name", name)
            putInt("sdk", session.api.version)
            putBoolean("buffering", state.buffering)
            putBoolean("ready", state.ready)
            state.activeDownloads?.let { putInt("downloads", it) }
            if (kind == INSTALL) putByteArray("archive", archive)
        }
        try { remote?.send(message) } catch (_: RemoteException) { fail() }
    }

    override fun onServiceConnected(component: ComponentName, service: IBinder) {
        if (!bound) return
        remote = Messenger(service)
        send(PROBE)
    }
    override fun onServiceDisconnected(component: ComponentName) = fail()
    override fun onBindingDied(component: ComponentName) = fail()
    override fun onNullBinding(component: ComponentName) = fail()
    private fun fail() {
        if (!bound) return
        close()
        onError()
    }
    override fun close() {
        scope.cancel()
        session.close()
        if (bound) context.unbindService(this)
        bound = false
        workerUid = -1
        remote = null
    }
}
