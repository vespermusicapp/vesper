package `in`.nishantapps.vesper

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import `in`.nishantapps.vesper.core.diagnostics.StartupTiming
import `in`.nishantapps.vesper.core.model.Screen
import `in`.nishantapps.vesper.data.session.SessionChallengeLayer
import `in`.nishantapps.vesper.data.updates.UpdateController
import `in`.nishantapps.vesper.playback.AudioPulse
import `in`.nishantapps.vesper.ui.settings.FeedbackPrompt
import `in`.nishantapps.vesper.ui.theme.StartupLogo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase:android.content.Context) {
        super.attachBaseContext(`in`.nishantapps.vesper.ui.localization.AppLanguages.wrapLegacy(newBase))
    }

    private val room get() = (application as VesperApplication).playbackRoom
    private var redirectedToOriginal = false
    private val mcpLibraryTools by lazy { `in`.nishantapps.vesper.integration.mcp.McpLibraryTools(room) }

    override fun onDestroy() {
        if (redirectedToOriginal) { super.onDestroy(); return }
        if(BuildConfig.DISCORD_PRESENCE_AVAILABLE) `in`.nishantapps.vesper.integration.discord.DiscordNative.detach(this)
        if (room.mcp.libraryTools === mcpLibraryTools) room.mcp.libraryTools = null
        super.onDestroy()
    }

    private val updates by viewModels<UpdateController>()
    private var pickPack by mutableStateOf(false)
    private var widgetOpen by mutableStateOf(false)
    private var packFullscreen by mutableStateOf(false)
    private var firstUiFrame=false
    private var normalCutoutMode:Int?=null
    private var renewalJob:kotlinx.coroutines.Job?=null
    private var mcpStartupJob: kotlinx.coroutines.Job? = null

    private fun scheduleSessionRenewal() {
        renewalJob?.cancel()
        renewalJob=lifecycleScope.launch {
            delay(750)
            if(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
                `in`.nishantapps.vesper.data.monochrome.MonochromeSessions.of(this@MainActivity).renewIfStale()
        }
    }
    private fun handleWidgetIntent(intent:Intent?) {
        pickPack=intent?.action=="in.nishantapps.vesper.CHOOSE_PACK"
        widgetOpen=intent?.action==`in`.nishantapps.vesper.widget.WidgetActionReceiver.OPEN
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
        room.mcp.handleBrowserPairingLink(intent.data)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Vesper)
        super.onCreate(savedInstanceState)
        // Only normal launcher startup redirects. Account, permission and pack-selection intents
        // still open the trusted Core setup activity when explicitly requested.
        if (intent?.action == Intent.ACTION_MAIN && intent?.data == null &&
            `in`.nishantapps.vesper.sandbox.launchSelectedStandaloneUi(this)) {
            redirectedToOriginal = true
            finish()
            return
        }
        if(BuildConfig.DISCORD_PRESENCE_AVAILABLE) `in`.nishantapps.vesper.integration.discord.DiscordNative.attach(this)
        StartupTiming.mark("activity_create")
        enableEdgeToEdge()
        if(android.os.Build.VERSION.SDK_INT>=28)normalCutoutMode=window.attributes.layoutInDisplayCutoutMode
        updateVideoSystemBars(savedInstanceState!=null && room.musicVideo.isOpen && room.screen==Screen.PLAYER)
        handleWidgetIntent(intent)
        if (savedInstanceState == null) room.mcp.handleBrowserPairingLink(intent.data)
        setContent {
            var showLogo by remember { mutableStateOf(savedInstanceState == null) }
            var reveal by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                firstUiFrame = true
                reveal = true
                StartupTiming.mark("initial_frames")
                room.connectPlayback()
                room.startSecondaryInitialization()
                scheduleSessionRenewal()
                updates.start()
            }
            // Music video uses the landscape canvas on phones. Tablets, multi-window and
            // devices that ignore orientation requests still get the responsive video layout.
            LaunchedEffect(room.musicVideo.isOpen,room.screen,packFullscreen) {
                val landscape=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                val videoFullscreen=room.musicVideo.isOpen && room.screen==Screen.PLAYER
                updateVideoSystemBars(videoFullscreen || packFullscreen)
                val phone=resources.configuration.smallestScreenWidthDp in 1..599
                if(videoFullscreen && phone && !isInMultiWindowMode) {
                    if(requestedOrientation!=landscape)requestedOrientation=landscape
                } else if(requestedOrientation==landscape) {
                    requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                `in`.nishantapps.vesper.sandbox.CoreEntry(room, updates, pickPack, { pickPack=false; intent?.action=null }, widgetOpen,
                    consumed = { widgetOpen = false }, packFullscreenChanged = { packFullscreen = it })
                SessionChallengeLayer()
                `in`.nishantapps.vesper.integration.mcp.McpConsent(room.mcp)
                `in`.nishantapps.vesper.integration.mcp.BrowserPairingConsent(room.mcp)
                if(showLogo)StartupLogo(reveal) {
                    showLogo=false
                    StartupTiming.mark("startup_reveal_complete")
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (redirectedToOriginal) return
        FeedbackPrompt(this).session()
        (application as VesperApplication).setCoreUiVisible(true)
        room.mcp.libraryTools = mcpLibraryTools
        if(firstUiFrame)scheduleSessionRenewal()
    }
    override fun onResume() {
        super.onResume()
        if (redirectedToOriginal) return
        room.mcp.setUiVisible(true)
        mcpStartupJob = lifecycleScope.launch { room.mcp.reconnectOnStartup() }
        room.refreshDeviceMusicAccess()
        AudioPulse.visualsVisible=true
    }

    override fun onPause() {
        if (redirectedToOriginal) { super.onPause(); return }
        mcpStartupJob?.cancel()
        room.mcp.setUiVisible(false)
        AudioPulse.visualsVisible=false
        super.onPause()
    }

    override fun onStop() {
        if (redirectedToOriginal) { super.onStop(); return }
        renewalJob?.cancel();renewalJob=null
        // Rotation recreates the screen but keeps the video.
        (application as VesperApplication).setCoreUiVisible(false)
        if(!isChangingConfigurations)room.leaveMusicVideoForBackground()
        super.onStop()
    }

    private fun updateVideoSystemBars(fullscreen:Boolean) {
        if(android.os.Build.VERSION.SDK_INT>=28) {
            val params=window.attributes
            val mode=if(fullscreen) {
                if(android.os.Build.VERSION.SDK_INT>=30)android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else normalCutoutMode ?: params.layoutInDisplayCutoutMode
            if(params.layoutInDisplayCutoutMode!=mode) {
                params.layoutInDisplayCutoutMode=mode
                window.attributes=params
            }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if(fullscreen)hide(WindowInsetsCompat.Type.systemBars())
            else {
                show(WindowInsetsCompat.Type.navigationBars())
                hide(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus)updateVideoSystemBars(packFullscreen || room.musicVideo.isOpen && room.screen==Screen.PLAYER)
    }
}
