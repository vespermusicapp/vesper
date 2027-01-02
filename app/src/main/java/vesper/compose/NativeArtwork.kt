package vesper.compose

import android.content.Context
import `in`.nishantapps.vesper.data.account.YouTubeSession
import `in`.nishantapps.vesper.playback.LastPlaybackStore
import `in`.nishantapps.vesper.ui.theme.FluidPigment

/** Preserve artwork cache scope checks without giving the pack the account session. */
internal class NativeArtwork(context: Context) {
    private val app = context.applicationContext
    private val store = LastPlaybackStore(app)
    fun readPigment(key: String) = store.readPigment(key)
    fun savePigment(key: String, pigment: FluidPigment, remoteRevision: Long?) {
        if (remoteRevision == null || YouTubeSession(app).revision == remoteRevision) {
            store.savePigment(key, pigment)
        }
    }
}
