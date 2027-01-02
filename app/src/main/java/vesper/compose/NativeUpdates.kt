package vesper.compose

import androidx.compose.runtime.Composable
import `in`.nishantapps.vesper.data.updates.UpdateController

/** Only update presentation and checks are exposed to the first-party UI. */
internal class NativeUpdates(private val controller: UpdateController) {
    val state get() = controller.state
    fun check() = controller.check()
    fun claimPrompt(tag: String) = controller.claimPrompt(tag)

    @Composable
    fun UpdateOptions(onChangelog: () -> Unit, asPage: Boolean = false, onDone: () -> Unit) =
        `in`.nishantapps.vesper.ui.settings.UpdateOptions(controller, onChangelog, asPage, onDone)
}
