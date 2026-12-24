package `in`.nishantapps.vesper.integration.mcp

import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import `in`.nishantapps.vesper.MainActivity
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.data.fonts.GoogleFontStore
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Night
import `in`.nishantapps.vesper.ui.localization.appText
import `in`.nishantapps.vesper.ui.theme.LocalAppFont
import `in`.nishantapps.vesper.ui.theme.appTypography
import `in`.nishantapps.vesper.ui.theme.artworkAccent

internal enum class ApprovalKind { OAUTH, BROWSER }
internal data class ApprovalTarget(val kind: ApprovalKind, val id: String)

/** OAuth consent is shown first; the pairing request remains queued until it is reviewed. */
internal fun backgroundApprovalTarget(uiVisible: Boolean, oauth: String?, pairing: String?): ApprovalTarget? =
    if (uiVisible) null else oauth?.let { ApprovalTarget(ApprovalKind.OAUTH, it) }
        ?: pairing?.let { ApprovalTarget(ApprovalKind.BROWSER, it) }

/** Compose needs a short-lived owner even though this is a window rather than an Activity. */
private class ApprovalWindowOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val state = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = state.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    fun start() {
        state.performAttach()
        state.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }
    fun close() {
        registry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

private class ApprovalRoot(context: Context) : FrameLayout(context) {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // Never accept an approval tap delivered through another obscuring window.
        val obscured = MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED
        if (event.flags and obscured != 0) return false
        return super.dispatchTouchEvent(event)
    }
}

/**
 * A real application-overlay window, independent of the MCP foreground service and Activity.
 * Only the visible approval card consumes touches; the rest of the current app remains usable.
 * Android can hide overlays on the lock screen or in secure apps; notifications are retained.
 */
internal class McpApprovalPresenter(private val app: Application, private val connect: McpConnect) {
    private val notificationManager = app.getSystemService(NotificationManager::class.java)
    private var notificationTarget: ApprovalTarget? = null
    private var currentRoot: ApprovalRoot? = null
    private var windowManager: WindowManager? = null
    private var windowOwner: ApprovalWindowOwner? = null
    private var overlayTarget: ApprovalTarget? = null

    init {
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { refresh() }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun deviceReady(): Boolean =
        app.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false &&
            app.getSystemService(PowerManager::class.java)?.isInteractive == true

    fun visibleFor(target: ApprovalTarget): Boolean {
        val root = currentRoot ?: return false
        return target == overlayTarget && target == connect.backgroundTarget() &&
            root.isAttachedToWindow && root.isShown && root.windowVisibility == View.VISIBLE &&
            Settings.canDrawOverlays(app) && deviceReady()
    }

    fun refresh() {
        val target = connect.backgroundTarget()
        updateNotification(target)
        if (target == null || !Settings.canDrawOverlays(app) || !deviceReady()) {
            removeWindow()
            return
        }
        if (target == overlayTarget && currentRoot?.isAttachedToWindow == true) return
        removeWindow()
        try {
            showWindow(target)
        } catch (failure: Exception) {
            Log.w("VesperMcp", "approval_overlay_unavailable type=${target.kind} error=${failure.javaClass.simpleName}")
            removeWindow()
        }
    }

    private fun showWindow(target: ApprovalTarget) {
        val base = if (Build.VERSION.SDK_INT >= 30) {
            val display = app.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
                ?: error("No display")
            app.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else app
        val context = ContextThemeWrapper(base, R.style.Theme_Vesper)
        val manager = context.getSystemService(WindowManager::class.java) ?: error("No window manager")
        val density = context.resources.displayMetrics.density
        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels / density
        val root = ApprovalRoot(context).apply { filterTouchesWhenObscured = true }
        val owner = ApprovalWindowOwner().apply { start() }
        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        root.setViewTreeViewModelStoreOwner(owner)
        val compose = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val font = GoogleFontStore.active.collectAsState().value?.family
                CompositionLocalProvider(LocalAppFont provides font) {
                    MaterialTheme(typography = appTypography(font),
                        colorScheme = darkColorScheme(background = Night, surface = Night, onSurface = Ink,
                            primary = artworkAccent(null))) {
                        Surface(shape = RoundedCornerShape(24.dp), color = Night,
                            modifier = Modifier.fillMaxWidth().heightIn(max = (screenHeight * .68f).coerceAtLeast(160f).dp)) {
                            Box {
                                when (target.kind) {
                                    ApprovalKind.OAUTH -> connect.consent?.takeIf { it.number == target.id }?.let { request ->
                                        ConsentBanner(request,
                                            deny = { if (visibleFor(target)) connect.decide(false) },
                                            allow = { if (visibleFor(target)) connect.decide(true) },
                                            openVesper = { openVesper(target) })
                                    }
                                    ApprovalKind.BROWSER -> if (connect.browserPairing == target.id) {
                                        BrowserPairingBanner(connect, target.id,
                                            allow = { if (visibleFor(target)) connect.approveBrowserPairingFromOverlay(target.id) },
                                            deny = { if (visibleFor(target)) connect.dismissBrowserPairing() },
                                            openVesper = { openVesper(target) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val width = minOf(screenWidth - (24 * density).toInt(), (560 * density).toInt()).coerceAtLeast(1)
        val params = WindowManager.LayoutParams(width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (12 * density).toInt()
            title = "Vesper MCP approval"
        }
        currentRoot = root
        windowOwner = owner
        windowManager = manager
        overlayTarget = target
        manager.addView(root, params)
        Log.d("VesperMcp", "approval_overlay_shown type=${target.kind}")
    }

    private fun openVesper(target: ApprovalTarget) {
        if (!visibleFor(target)) return
        runCatching {
            app.startActivity(Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { Log.w("VesperMcp", "approval_open_failed error=${it.javaClass.simpleName}") }
    }

    private fun removeWindow() {
        val root = currentRoot
        val manager = windowManager
        currentRoot = null
        windowManager = null
        overlayTarget = null
        if (root != null && manager != null) runCatching { manager.removeViewImmediate(root) }
        windowOwner?.close()
        windowOwner = null
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun updateNotification(target: ApprovalTarget?) {
        val notifications = notificationManager ?: return
        if (target == null) {
            if (notificationTarget != null) notifications.cancel(NOTIFICATION_ID)
            notificationTarget = null
            return
        }
        if (!notifications.areNotificationsEnabled()) return
        if (target == notificationTarget) return
        notifications.createNotificationChannel(NotificationChannel(CHANNEL,
            appText(R.string.ui_mcp_access_requests), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(app, 2,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = if (target.kind == ApprovalKind.BROWSER) R.string.ui_mcp_browser_pairing_title else R.string.ui_mcp_access_request
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_vesper).setContentTitle(appText(title))
            .setContentText(appText(R.string.ui_open_vesper_to_review_the_request))
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setTimeoutAfter(120_000).build()
        runCatching { notifications.notify(NOTIFICATION_ID, notification) }
            .onSuccess { notificationTarget = target }
    }

    private companion object {
        const val NOTIFICATION_ID = 7105
        const val CHANNEL = "mcp_access_requests"
    }
}
