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

// The fixture runs as Kotlin in an isolated process. No window, network or playback handles.
class UiWorker : Service() {
    private val endpoint = Messenger(Handler(Looper.getMainLooper()) { request ->
        val client = request.replyTo ?: return@Handler true
        try {
            check(Build.VERSION.SDK_INT >= 30 && Process.isIsolated())
            check(checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_DENIED)
            when (request.what) {
                PROBE -> client.send(Message.obtain(null, PROBE, Process.myUid(), 0))
                UPDATE -> client.send(sampleLayout(request.data, request.arg1 == 1))
            }
        } catch (_: RemoteException) {
            // Host closed.
        } catch (_: IllegalStateException) {
            runCatching { client.send(Message.obtain(null, FAILED)) }
        }
        true
    })

    override fun onBind(intent: Intent) = endpoint.binder
}

private fun sampleLayout(track: Bundle, playing: Boolean): Message {
    val title = track.getString("title").orEmpty().trim()
    val artist = track.getString("artist").orEmpty().trim()
    return Message.obtain(null, FRAME).apply {
        data = Bundle().apply {
            putString("headline", title.ifBlank { "Start a song in Vesper" })
            putString("subtitle", artist)
            putInt("accent", if (playing) 0xFFB4E9CF.toInt() else 0xFFFFC7AD.toInt())
        }
    }
}
