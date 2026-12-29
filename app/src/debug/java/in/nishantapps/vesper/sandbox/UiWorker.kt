package `in`.nishantapps.vesper.sandbox

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.*
import android.view.SurfaceControlViewHost
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.*
import androidx.savedstate.*

internal const val PROBE = 1
internal const val MOUNT = 2
internal const val UPDATE = 3
internal const val TOGGLE = 4
internal const val FAILED = 5

// Only the bundled debug fixture runs here. No file paths, URLs or arbitrary classes.
class UiWorker : Service() {
    private var surface: SurfaceControlViewHost? = null
    private var owner: UiOwner? = null
    private val now = mutableStateOf(NowPlaying())
    private val endpoint = Messenger(Handler(Looper.getMainLooper()) { request ->
        val client = request.replyTo ?: return@Handler true
        try {
            check(Process.isIsolated())
            check(checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_DENIED)
            when (request.what) {
                PROBE -> client.send(Message.obtain(null, PROBE, Process.myUid(), 0))
                MOUNT -> mount(request, client)
                UPDATE -> now.value = NowPlaying(
                    request.data.getString("title").orEmpty(),
                    request.data.getString("artist").orEmpty(),
                    request.arg1 == 1
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("UiWorker", "Isolated preview failed", e)
            runCatching { client.send(Message.obtain(null, FAILED)) }
        }
        true
    })

    override fun onBind(intent: Intent) = endpoint.binder

    @Suppress("DEPRECATION")
    private fun mount(request: Message, client: Messenger) {
        check(Build.VERSION.SDK_INT >= 30)
        release()
        val display = getSystemService(DisplayManager::class.java)
            .getDisplay(request.data.getInt("display"))
        val context = createDisplayContext(display)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null)
        val host = SurfaceControlViewHost(context, display, request.data.getBinder("host"))
        surface = host
        val lifecycle = UiOwner()
        owner = lifecycle
        val content = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycle)
            setViewTreeSavedStateRegistryOwner(lifecycle)
            setContent {
                SamplePlayer(now.value) {
                    runCatching { client.send(Message.obtain(null, TOGGLE)) }
                }
            }
        }
        content.viewTreeObserver.addOnDrawListener(object : android.view.ViewTreeObserver.OnDrawListener {
            private var first = true
            override fun onDraw() {
                if (first) android.util.Log.i("UiWorker", "First Compose draw in isolated worker")
                first = false
            }
        })
        host.setView(content, request.arg1, request.arg2)
        val pkg = checkNotNull(host.surfacePackage)
        try {
            client.send(Message.obtain(null, MOUNT).apply {
                data = Bundle().apply { putParcelable("surface", pkg) }
            })
        } finally {
            pkg.release()
        }
    }

    private fun release() {
        owner?.lifecycle?.currentState = Lifecycle.State.DESTROYED
        owner = null
        surface?.release()
        surface = null
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }
}

private class UiOwner : SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry
    init {
        controller.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
    }
}
