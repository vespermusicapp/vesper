package `in`.nishantapps.vesper

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.core.diagnostics.StartupTiming
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.session.SessionChallengeLayer
import `in`.nishantapps.vesper.data.home.*
import `in`.nishantapps.vesper.data.updates.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.insights.*
import `in`.nishantapps.vesper.ui.insights.*
import `in`.nishantapps.vesper.playback.audio.EqPreset
import `in`.nishantapps.vesper.ui.account.*
import `in`.nishantapps.vesper.ui.adaptive.AdaptiveRoom
import `in`.nishantapps.vesper.ui.adaptive.SidePlayerHost
import `in`.nishantapps.vesper.ui.adaptive.LocalAdaptiveLayout
import `in`.nishantapps.vesper.ui.album.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.home.*
import `in`.nishantapps.vesper.ui.library.*
import `in`.nishantapps.vesper.ui.navigation.*
import `in`.nishantapps.vesper.ui.onboarding.*
import `in`.nishantapps.vesper.ui.player.*
import `in`.nishantapps.vesper.ui.player.share.ShareClipContent
import `in`.nishantapps.vesper.ui.player.share.SongShareSheet
import `in`.nishantapps.vesper.ui.player.share.ClipShareTarget
import `in`.nishantapps.vesper.ui.playlists.*
import `in`.nishantapps.vesper.ui.search.*
import `in`.nishantapps.vesper.ui.settings.*
import `in`.nishantapps.vesper.extensions.ExtensionManagerContent
import `in`.nishantapps.vesper.extensions.uiRoute
import `in`.nishantapps.vesper.ui.theme.*

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.*

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase:android.content.Context) {
        super.attachBaseContext(`in`.nishantapps.vesper.ui.localization.AppLanguages.wrapLegacy(newBase))
    }

    private val room by viewModels<RoomModel>()
    private val mcpLibraryTools by lazy { `in`.nishantapps.vesper.integration.mcp.McpLibraryTools(room) }

    override fun onDestroy() {
        if(BuildConfig.DISCORD_PRESENCE_AVAILABLE) `in`.nishantapps.vesper.integration.discord.DiscordNative.detach(this)
        if (room.mcp.libraryTools === mcpLibraryTools) room.mcp.libraryTools = null
        super.onDestroy()
    }

    private val updates by viewModels<UpdateController>()
    private var pickPack by mutableStateOf(false)
    private var widgetOpen by mutableStateOf(false)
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
            LaunchedEffect(room.musicVideo.isOpen,room.screen) {
                val landscape=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                val videoFullscreen=room.musicVideo.isOpen && room.screen==Screen.PLAYER
                updateVideoSystemBars(videoFullscreen)
                val phone=resources.configuration.smallestScreenWidthDp in 1..599
                if(videoFullscreen && phone && !isInMultiWindowMode) {
                    if(requestedOrientation!=landscape)requestedOrientation=landscape
                } else if(requestedOrientation==landscape) {
                    requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                `in`.nishantapps.vesper.sandbox.CoreEntry(room, updates, pickPack, { pickPack=false; intent?.action=null }, widgetOpen) { widgetOpen = false }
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
        FeedbackPrompt(this).session()
        room.setUiVisible(true)
        room.mcp.libraryTools = mcpLibraryTools
        if(firstUiFrame)scheduleSessionRenewal()
    }
    override fun onResume() {
        super.onResume()
        room.mcp.setUiVisible(true)
        mcpStartupJob = lifecycleScope.launch { room.mcp.reconnectOnStartup() }
        room.refreshDeviceMusicAccess()
        AudioPulse.visualsVisible=true
    }

    override fun onPause() {
        mcpStartupJob?.cancel()
        room.mcp.setUiVisible(false)
        AudioPulse.visualsVisible=false
        super.onPause()
    }

    override fun onStop() {
        renewalJob?.cancel();renewalJob=null
        // Rotation recreates the screen but keeps the video.
        room.setUiVisible(false)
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
        if(hasFocus)updateVideoSystemBars(room.musicVideo.isOpen && room.screen==Screen.PLAYER)
    }
}
