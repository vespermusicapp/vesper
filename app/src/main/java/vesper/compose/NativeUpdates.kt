package vesper.compose

import android.content.Context
import `in`.nishantapps.vesper.data.updates.UpdateController

/** The host selects and verifies the update. The UI cannot supply an APK or URL. */
internal class NativeUpdates(private val controller: UpdateController) {
    val state get() = controller.state
    fun check() = controller.check()
    fun claimPrompt(tag: String) = controller.claimPrompt(tag)

    fun install(context: Context, onMessage: (String) -> Unit) =
        controller.install(context, onMessage)
}
