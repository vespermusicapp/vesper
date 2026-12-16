package `in`.nishantapps.vesper.ui.components

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView

/** A renderer-exited WebView must never be loaded or reused. Compose may
 * release it later, so destruction is idempotent. */
internal class ManagedWebView(context:Context):WebView(context) {
    private var disposed=false
    fun dispose(rendererExited:Boolean=false) {
        if(disposed)return
        disposed=true
        if(!rendererExited)runCatching{stopLoading()}
        (parent as? ViewGroup)?.removeView(this)
        destroy()
    }
}
