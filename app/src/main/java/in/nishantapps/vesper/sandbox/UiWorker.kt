package `in`.nishantapps.vesper.sandbox

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*

internal const val PROBE = 1
internal const val UPDATE = 3
internal const val FAILED = 5
internal const val FRAME = 6

internal const val INSTALL = 7

class UiWorker : Service() {
    private var pack: vesper.pack.PlayerPack? = null
    private var active = ""
    private val endpoint = Messenger(Handler(Looper.getMainLooper()) { request ->
        val client = request.replyTo ?: return@Handler true
        try {
            check(!Process.isApplicationUid(Process.myUid()))
            if (Build.VERSION.SDK_INT >= 28) check(Process.isIsolated())
            check(checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_DENIED)
            when (request.what) {
                PROBE -> client.send(Message.obtain(null, PROBE, Process.myUid(), 0))
                INSTALL, UPDATE -> {
                    val name = request.data.getString("name") ?: return@Handler true
                    require(name != "Original")
                    val candidate = if (request.what == INSTALL) {
                        val dex = verifiedDex(name, checkNotNull(request.data.getByteArray("archive")))
                        val loader = dalvik.system.InMemoryDexClassLoader(
                            java.nio.ByteBuffer.wrap(dex), javaClass.classLoader)
                        val type = loader.loadClass("vesper.plugin.Entry")
                        check(type.classLoader === loader)
                        type.getDeclaredConstructor().newInstance() as vesper.pack.PlayerPack
                    } else {
                        if (active != name) return@Handler true
                        checkNotNull(pack)
                    }
                    val layout = if (candidate is vesper.pack.ReactivePack) {
                        require(candidate.minimumSdk in 1..request.data.getInt("sdk"))
                        candidate.layout(vesper.pack.PackState(
                            request.arg1 == 1, request.arg2 == 1,
                            request.data.getBoolean("buffering"), request.data.getBoolean("ready"),
                            request.data.getInt("downloads", -1).takeIf { it in 0..10000 }
                        ))
                    } else candidate.layout(request.arg1 == 1, request.arg2 == 1)
                    val result = Bundle().apply {
                        putString("name", name)
                        putIntArray("playerTree", vesper.pack.TreeCodec.encode(layout.player))
                        putIntArray("pageTree", vesper.pack.TreeCodec.encode(layout.pages))
                        putInt("bg", layout.background)
                        putInt("fg", layout.foreground)
                        putInt("accent", layout.accent)
                        putInt("size", layout.titleSp)
                        putBoolean("center", layout.centered)
                        putStringArrayList("tabs", ArrayList(layout.tabs))
                        putStringArrayList("home", ArrayList(layout.home))
                        putStringArrayList("library", ArrayList(layout.library))
                        putInt("columns", layout.columns)
                        putInt("corner", layout.cornerDp)
                        putInt("transition", layout.transitionMs)
                        putInt("rotation", layout.rotationMs)
                        putStringArrayList("rows", ArrayList(layout.rows))
                    }
                    pack = candidate
                    active = name
                    client.send(Message.obtain(null, FRAME).apply { data = result })
                }
            }
        } catch (_: RemoteException) {
            // Host closed.
        } catch (error: Throwable) {
            android.util.Log.e("UiWorker", "Pack rejected", error)
            runCatching { client.send(Message.obtain(null, FAILED)) }
        }
        true
    })

    override fun onBind(intent: Intent) = endpoint.binder
}
