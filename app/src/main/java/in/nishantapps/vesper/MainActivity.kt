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
            // Draw the lightweight logo first; compose Home behind it on the next frame.
            var showLogo by remember { mutableStateOf(savedInstanceState==null) }
            var mountHome by remember { mutableStateOf(savedInstanceState!=null) }
            var reveal by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                withFrameNanos { }
                mountHome=true
                StartupTiming.mark("startup_logo_ready")
            }
            if(mountHome) {
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    withFrameNanos { }
                    firstUiFrame=true
                    StartupTiming.mark("initial_frames")
                    room.connectPlayback()
                    scheduleSessionRenewal()
                    delay(350)
                    room.startSecondaryInitialization()
                    StartupTiming.mark("secondary_initialized")
                    delay(500)
                    updates.start()
                }
                LaunchedEffect(widgetOpen,room.currentRecord) {
                    if(widgetOpen){room.showPlayer();widgetOpen=false}
                }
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
            LaunchedEffect(mountHome,showLogo) {
                if(!mountHome || !showLogo)return@LaunchedEffect
                // Never trap an offline user behind a splash. A real loading/error state is
                // revealed if Home is slow, and widget launches may reveal their player.
                kotlinx.coroutines.withTimeoutOrNull(STARTUP_MAX_WAIT_MS) {
                    snapshotFlow { room.startupHomeDrawn || room.screen!=Screen.HOME }.first { it }
                }
                withFrameNanos { }
                reveal=true
                StartupTiming.mark("startup_reveal")
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if(mountHome) {
                    RecordRoom(room,updates)
                    SessionChallengeLayer()
                    `in`.nishantapps.vesper.integration.mcp.McpConsent(room.mcp)
                    `in`.nishantapps.vesper.integration.mcp.BrowserPairingConsent(room.mcp)
                }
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
@Composable
internal fun RecordRoom(m:RoomModel,updates:UpdateController) {
    val playingRecord=m.currentRecord
    val playingTrack=playingRecord?.tracks?.getOrNull(m.trackIndex)
    val themeRecord=playingRecord?.let { r -> playingTrack?.let(r::forQueueTrack) ?: r }
    val prepared=rememberPreparedFluid(themeRecord,m.youtubeAccountRevision)
    val target=remember(prepared) { artworkAccent(prepared?.takeIf { it.fromArtwork }?.pigment) }
    val accent by androidx.compose.animation.animateColorAsState(target,
        tween(1800,easing=FastOutSlowInEasing),label="artwork accent")
    val fontContext=androidx.compose.ui.platform.LocalContext.current.applicationContext
    val appFont by `in`.nishantapps.vesper.data.fonts.GoogleFontStore.active.collectAsState()
    LaunchedEffect(fontContext){`in`.nishantapps.vesper.data.fonts.GoogleFontStore.initialize(fontContext)}
    val typography=remember(appFont){`in`.nishantapps.vesper.ui.theme.appTypography(appFont?.family)}
    CompositionLocalProvider(`in`.nishantapps.vesper.ui.theme.LocalAppFont provides appFont?.family) {
    MaterialTheme(typography=typography,colorScheme=darkColorScheme(background=Night,surface=Color(0xff251d27),onSurface=Ink,
        primary=accent,onPrimary=Night,primaryContainer=artworkTrackColor(accent),onPrimaryContainer=Ink,
        secondary=accent,tertiary=accent)) {
        Box(Modifier.fillMaxSize()) {
            val sideHost=remember{SidePlayerHost()}
            AdaptiveRoom(m,themeRecord,prepared,sideHost) { RecordRoomContent(m,themeRecord,prepared,updates,sideHost) }
            // Monochrome's playback gate lives here: it renders nothing until a session needs
            // renewing, then shows the 300×65 Turnstile widget (off-screen while it solves itself).
            val gateContext=androidx.compose.ui.platform.LocalContext.current
            val monochromeSession=remember(gateContext) {
                `in`.nishantapps.vesper.data.monochrome.MonochromeSessions.of(gateContext)
            }
            MonochromeChallengeHost(monochromeSession,
                Modifier.align(Alignment.BottomCenter).padding(bottom=96.dp))
        }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun RecordRoomContent(m:RoomModel,themeRecord:Record?,prepared:PreparedFluid?,updates:UpdateController,sideHost:SidePlayerHost) {
    val audio=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ it?.let { uri->m.importAudio(uri) } }
    val playlistImport=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(m::importPlaylistFile) }
    var exportId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val exportJson=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        exportId?.let { id -> if(uri!=null)m.exportPlaylistFile(id,uri) }
        exportId=null
    }
    val exportM3u=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        exportId?.let { id -> if(uri!=null)m.exportPlaylistFile(id,uri,true) }
        exportId=null
    }
    fun exportPlaylist(record:Record,m3u:Boolean) {
        exportId=record.id
        val name=record.title.replace(Regex("""[^\p{L}\p{N} _-]"""),"_").take(70).ifBlank { "playlist" }
        if(m3u)exportM3u.launch("$name.m3u") else exportJson.launch("$name.vesper.json")
    }
    var coverFor by remember { mutableStateOf<Record?>(null) }
    val cover=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri -> val record=coverFor; if(uri!=null && record!=null)m.setCover(record,uri) }
    val chooseCover:(Record)->Unit={ coverFor=it;cover.launch(arrayOf("image/*")) }
    var sheet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(sheet) {
        if (!FeatureFlags.EXTENSIONS && sheet == "Extensions") sheet = null
    }
    var settingsCategory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    val discordIntegrationStatus=`in`.nishantapps.vesper.ui.settings.observeDiscordIntegrationStatus()
    val discordAuthenticated=discordIntegrationStatus==`in`.nishantapps.vesper.integration.discord.DiscordAccountStatus.CONNECTED
    LaunchedEffect(settingsCategory,discordAuthenticated) {
        if(settingsCategory==SettingsCategory.DISCORD &&
            `in`.nishantapps.vesper.ui.settings.currentDiscordIntegrationStatus()!=`in`.nishantapps.vesper.integration.discord.DiscordAccountStatus.CONNECTED)settingsCategory=SettingsCategory.INTEGRATIONS
    }
    val discordSettingsRequested by `in`.nishantapps.vesper.integration.discord.DiscordAccountOAuth.openSettings.collectAsState()
    LaunchedEffect(discordSettingsRequested) {
        if(discordSettingsRequested) {
            sheet=null
            m.navigate(Screen.SETTINGS)
            settingsCategory=if(discordAuthenticated)SettingsCategory.DISCORD else SettingsCategory.INTEGRATIONS
            `in`.nishantapps.vesper.integration.discord.DiscordAccountOAuth.consumeSettings()
        }
    }
    var lastPlaybackFormat by remember { mutableStateOf<ActiveAudioFormat?>(null) }
    fun openPlayerSheet(route:String) {
        val destination=settingsDestinationForRoute(route)
        if(destination!=null) {
            sheet=null
            settingsCategory=destination
            if(m.screen!=Screen.SETTINGS)m.navigate(Screen.SETTINGS)
        } else if(route=="Playback quality") {
            val format=ActiveAudioQuality.current.value
            val trackId=m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id
            if(format!=null && format.trackId==trackId && format.origin!=PlaybackOrigin.LOCAL) {
                lastPlaybackFormat=format
                sheet=route
            }
        } else sheet=route
    }
    LaunchedEffect(sheet) {
        val route=sheet
        if(route!=null && settingsDestinationForRoute(route)!=null)openPlayerSheet(route)
    }
    // The panel uses the same track-checked quality dialog and queue sheet.
    SideEffect { sideHost.openSheet=::openPlayerSheet }
    DisposableEffect(sideHost) { onDispose { sideHost.openSheet=null;sideHost.modalOpen=false } }
    // Keep the last frame for the sheet exit animation, but never allow changes to a different track.
    val qualityTrackId=m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id
    LaunchedEffect(sheet,qualityTrackId) {
        if(sheet=="Playback quality") {
            val openedId=lastPlaybackFormat?.trackId
            if(openedId!=qualityTrackId) { sheet=null;return@LaunchedEffect }
            PlaybackQualitySelection.requestedTrack.value=openedId
            try {
                ActiveAudioQuality.current.collect { format ->
                    if(format!=null) {
                        if(format.trackId!=openedId || format.origin==PlaybackOrigin.LOCAL)sheet=null
                        else lastPlaybackFormat=format
                    }
                }
            } finally {PlaybackQualitySelection.requestedTrack.value=null}
        }
    }
    var insightPeriod by remember { mutableStateOf(InsightPeriod.WEEK) }
    var chosenMix by remember(m.youtubeAccountRevision) { mutableStateOf<Record?>(null) }
    val insightScope=rememberCoroutineScope()
    var playlistSong by remember { mutableStateOf<SongMenuTarget?>(null) }
    var clipSong by remember { mutableStateOf<Record?>(null) }
    var sharePosition by remember { mutableLongStateOf(0L) }
    var storyTarget by remember { mutableStateOf<ClipShareTarget?>(null) }
    var playlistSort by remember(m.selected?.id) { mutableStateOf(PlaylistSort.MANUAL) }
    var libraryLayoutTarget by remember { mutableStateOf(LibraryLayoutTarget.ALL) }
    var confirmHomeReset by remember { mutableStateOf(false) }
    var showAccountLogin by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var homeEditing by remember { mutableStateOf(false) }
    var homePicker by remember { mutableStateOf(false) }
    var homeMenu by remember { mutableStateOf<HomeMenuAnchor?>(null) }
    LaunchedEffect(m.screen) { if (m.screen != Screen.HOME) homeEditing = false }
    LaunchedEffect(homeEditing) { if(!homeEditing) { homePicker=false;homeMenu=null } }
    val editingHome = m.screen==Screen.HOME && homeEditing
    val context=androidx.compose.ui.platform.LocalContext.current
    val releasePrefs=remember(context){context.getSharedPreferences("release_notes",0)}
    val previousVersion=remember { releasePrefs.getString("seen_version",null) }
    LaunchedEffect(Unit) {
        val updated=runCatching {
            @Suppress("DEPRECATION")
            val info=context.packageManager.getPackageInfo(context.packageName,0)
            info.lastUpdateTime>info.firstInstallTime
        }.getOrDefault(false)
        if(`in`.nishantapps.vesper.data.updates.shouldShowChangelog(previousVersion,BuildConfig.VERSION_NAME,updated,BuildConfig.DEBUG)) {
            sheet="What's new"
        } else releasePrefs.edit().putString("seen_version",BuildConfig.VERSION_NAME).apply()
    }
    // Download progress is only useful if notifications are allowed; ask once, when useful.
    val notificationPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    if(m.hasActiveDownloads && android.os.Build.VERSION.SDK_INT>=33) {
        LaunchedEffect(Unit) {
            val granted=context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if(!granted)notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val feedbackPrompt=remember(context){FeedbackPrompt(context.applicationContext)}
    val tour=remember(context){TourController(context.applicationContext)}
    val tourRegistry=remember{TourRegistry()}
    val tourTarget=tour.step?.target?.let { tourRegistry.bounds[it] }?.takeIf{it.width>0 && it.height>0}

    val homeViewport=remember(m.youtubeAccountRevision) { HomeViewportStore(context,playbackScope(context)) }
    var homeHeaderCollapsed by remember(homeViewport) { mutableStateOf(homeViewport.headerCollapsed) }
    val homeScroll = key(m.youtubeAccountRevision) { rememberLazyListState() }
    val searchScroll = rememberLazyListState()
    val libraryScroll = rememberLazyListState()
    LaunchedEffect(settingsCategory) {
        if (!FeatureFlags.EXTENSIONS && settingsCategory == SettingsCategory.EXTENSIONS) settingsCategory = null
    }
    val openMcpSettingsRequested = m.mcp.openSettingsRequested
    LaunchedEffect(openMcpSettingsRequested) {
        if (openMcpSettingsRequested) {
            m.navigate(Screen.SETTINGS)
            settingsCategory = SettingsCategory.MCP
            m.mcp.consumeOpenMcpSettings()
        }
    }
    val mcpHostPage = m.screen == Screen.SETTINGS && settingsCategory == SettingsCategory.MCP && m.mcp.active
    // Each destination owns its scroll position throughout the incoming/outgoing animation.
    val settingsScrolls=(listOf<SettingsCategory?>(null)+SettingsCategory.entries).associateWith { category ->
        key(category) { rememberScrollState() }
    }
    val settingsScroll=settingsScrolls.getValue(settingsCategory)
    val browseScroll = rememberLazyListState()
    val adaptiveLayout=LocalAdaptiveLayout.current
    val effectiveMiniStyle=if(adaptiveLayout.compact || adaptiveLayout.short)MiniPlayerStyle.COMPACT else m.miniPlayerStyle
    val miniRecord = m.currentRecord?.takeIf { !it.isDemo && it.tracks.getOrNull(m.trackIndex) != null }
    val executableExtensions = `in`.nishantapps.vesper.extensions.rememberExecutableExtensions()
    val activeHomeExtension = executableExtensions.firstOrNull { it.enabled && "home" in it.manifest.screens }
    var customChromeOwner by remember { mutableStateOf<String?>(null) }
    val extensionChrome = m.screen == Screen.HOME && !homeEditing && activeHomeExtension != null &&
        customChromeOwner == activeHomeExtension.manifest.id
    // Only reserve room at the end of scrollable content, never shrink its viewport.
    val chromeClearance = 82.dp + if (miniRecord != null && !adaptiveLayout.twoPane && !extensionChrome) effectiveMiniStyle.height.dp else 0.dp
    val homeClearance by animateDpAsState(if(editingHome)0.dp else chromeClearance,tween(300,easing=FastOutSlowInEasing),label="home edit clearance")
    // Reserve the header/cutout only at the beginning of scrollable feeds.
    // The viewport itself extends behind the former status-bar area.
    val topClearance = 64.dp + WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val feedInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    // Settings owns its keyboard avoidance inside scrollable content, not its panel shell.
    val settingsInsets=WindowInsets.systemBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom)
    LaunchedEffect(m.remoteBrowseTitle) { browseScroll.scrollToItem(0) }
    LaunchedEffect(m.searchInput, m.searchTab, m.playlistSearchFilter, m.source) { searchScroll.scrollToItem(0) }
    LaunchedEffect(m.message) { m.message?.let { message=it; m.message=null } }
    LaunchedEffect(message) { if(message!=null) { delay(2800);message=null } }
    BackHandler(m.screen!=Screen.HOME || sheet!=null || m.songMenu!=null || m.qualityDetails!=null || homeEditing || confirmHomeReset) {
        if(m.qualityDetails!=null)m.closeQualityDetails() else if(m.songMenu!=null) m.closeSongMenu() else if(confirmHomeReset) confirmHomeReset=false else if(sheet!=null) sheet=null else if(homePicker) homePicker=false else if(homeEditing) homeEditing=false else if(m.screen==Screen.SETTINGS && settingsCategory!=null) settingsCategory=settingsParent(settingsCategory) else m.back()
    }
    val showChrome=m.screen in listOf(Screen.HOME,Screen.SEARCH,Screen.LIBRARY,Screen.BROWSE,Screen.SETTINGS)
    val bottomModalOpen = sheet!=null || m.songMenu!=null || showAccountLogin || confirmHomeReset || homePicker || homeMenu!=null
    val searchKeyboardVisible=m.screen in listOf(Screen.SEARCH,Screen.SETTINGS) && WindowInsets.ime.getBottom(LocalDensity.current)>0
    val showMini = !extensionChrome && !adaptiveLayout.twoPane && !editingHome && !bottomModalOpen && !searchKeyboardVisible && miniRecord != null && (showChrome || m.screen == Screen.ALBUM)
    val miniVisibility=remember { MutableTransitionState(showMini) }
    miniVisibility.targetState=showMini
    val miniLens=miniVisibility.currentState || miniVisibility.targetState
    val atTop by remember(m.screen,settingsScroll) { derivedStateOf {
        when(m.screen) {
            Screen.HOME -> !homeScroll.canScrollBackward
            Screen.SEARCH -> !searchScroll.canScrollBackward
            Screen.LIBRARY -> !libraryScroll.canScrollBackward
            Screen.SETTINGS -> !settingsScroll.canScrollBackward
            Screen.BROWSE -> !browseScroll.canScrollBackward
            else -> true
        }
    } }
    val scrolling by remember(m.screen,settingsScroll) { derivedStateOf {
        when(m.screen) {
            Screen.HOME -> homeScroll.isScrollInProgress
            Screen.SEARCH -> searchScroll.isScrollInProgress
            Screen.LIBRARY -> libraryScroll.isScrollInProgress
            Screen.SETTINGS -> settingsScroll.isScrollInProgress
            Screen.BROWSE -> browseScroll.isScrollInProgress
            else -> false
        }
    } }
    var headerCollapsed by remember(m.screen) { mutableStateOf(false) }
    LaunchedEffect(atTop,m.screen) { if(atTop && m.screen!=Screen.HOME) headerCollapsed = false }
    fun collapseHeader(value: Boolean) {
        if(m.screen==Screen.HOME) {
            homeHeaderCollapsed=value
            homeViewport.setHeaderCollapsed(value)
        } else headerCollapsed=value
    }
    val threshold = with(LocalDensity.current) { 12.dp.toPx() }
    val headerScroll = remember(m.screen,threshold,homeViewport) {
        object : NestedScrollConnection {
            private var travel = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // Observe vertical feed motion without consuming it or changing the scroll position.
                if (source == NestedScrollSource.UserInput && abs(consumed.y) > abs(consumed.x) && consumed.y != 0f) {
                    if (travel * consumed.y < 0f) travel = 0f
                    travel += consumed.y
                    if (travel <= -threshold) { collapseHeader(true); travel = 0f }
                    else if (travel >= threshold) { collapseHeader(false); travel = 0f }
                }
                return Offset.Zero
            }
        }
    }
    val showHeader = !extensionChrome && m.screen !in listOf(Screen.SEARCH,Screen.LIBRARY) && showChrome && (atTop || !(if(m.screen==Screen.HOME)homeHeaderCollapsed else headerCollapsed) || homeEditing)
    val glassHeader = showChrome && !atTop
    val headerVisibility = remember { MutableTransitionState(showHeader) }
    headerVisibility.targetState = showHeader
    var interacting by remember { mutableStateOf(false) }
    var activityTick by remember { mutableIntStateOf(0) }
    var navIdle by remember { mutableStateOf(false) }
    val idleAllowed = tour.group==null && m.hideIdleNavigation && showChrome && showMini && m.playing && !homeEditing && sheet == null && !showAccountLogin && !confirmHomeReset && !homePicker && homeMenu==null
    LaunchedEffect(idleAllowed, interacting, scrolling, activityTick, m.screen, m.searchInput, m.source) {
        navIdle = false
        if (idleAllowed && !interacting && !scrolling) {
            delay(5_000L)
            navIdle = true
        }
    }
    val showNav = !editingHome && !bottomModalOpen && !searchKeyboardVisible && showChrome && (!idleAllowed || !navIdle || interacting || scrolling)
    // Wait for real controls and navigation animations; never spotlight a missing mini-player.
    val candidateTour=when {
        bottomModalOpen || editingHome || searchKeyboardVisible -> null
        m.screen==Screen.HOME && tour.progress.canShow(TourGroup.HOME) -> TourGroup.HOME
        m.screen==Screen.PLAYER && miniRecord!=null && tour.progress.canShow(TourGroup.PLAYER) -> TourGroup.PLAYER
        showMini && tour.progress.canShow(TourGroup.MINI) -> TourGroup.MINI
        else -> null
    }
    LaunchedEffect(candidateTour,tour.group) {
        if(tour.group!=null && tour.group!=candidateTour)tour.suspendTour()
        if(candidateTour!=null && tour.group==null) {
            delay(550)
            tour.start(candidateTour)
        }
    }
    LaunchedEffect(tour.group,tour.index,tourTarget!=null) {
        if(tour.group!=null && tourTarget==null) {
            delay(1800)
            if(tour.step?.target?.let{tourRegistry.bounds[it]}?.let{it.width>0 && it.height>0}!=true)tour.next()
        }
    }
    val navVisibility = remember { MutableTransitionState(showNav) }
    navVisibility.targetState = showNav
    val headerLens = glassHeader && (headerVisibility.currentState || headerVisibility.targetState)
    val navLens = navVisibility.currentState || navVisibility.targetState
    var navBounds by remember { mutableStateOf<Rect?>(null) }
    var miniBounds by remember { mutableStateOf<Rect?>(null) }
    var headerBounds by remember { mutableStateOf<Rect?>(null) }
    var addWidgetBounds by remember { mutableStateOf<Rect?>(null) }
    var doneBounds by remember { mutableStateOf<Rect?>(null) }
    var modalBounds by remember { mutableStateOf<Rect?>(null) }
    val activePopup=when {
        showAccountLogin -> "login"
        confirmHomeReset -> "reset"
        m.qualityDetails!=null -> "quality-details"
        m.songMenu!=null -> "song-menu"
        sheet!=null -> "sheet:"+sheet
        editingHome && homePicker -> "widgets"
        editingHome && homeMenu!=null -> "layout"
        else -> null
    }
    SideEffect { sideHost.modalOpen=activePopup!=null || tourTarget!=null }
    LaunchedEffect(activePopup,tour.group,m.screen,editingHome) {
        if(activePopup==null && tour.group==null && m.screen==Screen.HOME && !editingHome && feedbackPrompt.eligible()) {
            delay(5000)
            if(feedbackPrompt.eligible()) { feedbackPrompt.defer(); sheet="Feedback" }
        }
    }
    // Collect progress inside the update sheet; only observe readiness here,
    // to avoid recomposing the entire playback UI with every downloaded chunk.
    val readyTag by produceState<String?>(null,updates) {
        updates.state.collect { state -> value=(state as? AppUpdateState.Ready)?.update?.release?.tag }
    }
    LaunchedEffect(readyTag,activePopup,editingHome,storyTarget) {
        val tag=readyTag ?: return@LaunchedEffect
        if(activePopup=="sheet:Software update")updates.claimPrompt(tag)
        else if(activePopup==null && !editingHome && storyTarget==null && updates.claimPrompt(tag)) {
            sheet="Software update"
        }
    }
    var lastPopup by remember { mutableStateOf<String?>(null) }
    var lastSong by remember { mutableStateOf<SongMenuTarget?>(null) }
    var lastQuality by remember { mutableStateOf(m.qualityDetails) }
    var lastMenu by remember { mutableStateOf<HomeMenuAnchor?>(null) }
    SideEffect {
        if(activePopup!=null) lastPopup=activePopup
        if(homeMenu!=null) lastMenu=homeMenu
        m.songMenu?.let { lastSong=it }
        m.qualityDetails?.let{lastQuality=it}
    }
    val modalVisibility=remember { MutableTransitionState(false) }
    modalVisibility.targetState=activePopup!=null
    val modalLens=modalVisibility.currentState || modalVisibility.targetState
    val shownPopup=activePopup ?: lastPopup
    LaunchedEffect(modalLens) { if(!modalLens)modalBounds=null }
    val modalFocus=androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(activePopup) {
        if(activePopup!=null) modalFocus.clearFocus(force=true)
    }
    LaunchedEffect(homeMenu,m.remoteHomeSections,m.remoteHome,m.remoteExplore) {
        val key=homeMenu?.key
        if(key!=null && homeSections(m).none { it.homeKey()==key })homeMenu=null
    }
    fun dismissPopup(returnToParent:Boolean=false) {
        when(shownPopup) {
            "login" -> if(!m.youtubeAccountBusy) { m.cancelYoutubeLogin();showAccountLogin=false }
            "reset" -> confirmHomeReset=false
            "widgets" -> homePicker=false
            "layout" -> homeMenu=null
            "quality-details" -> m.closeQualityDetails()
            "song-menu" -> m.closeSongMenu()
            "sheet:Personal mix" -> sheet=if(returnToParent)"Made for you" else null
            "sheet:Collection sort", "sheet:Find in collection" ->
                sheet=if(returnToParent && m.selected!=null)
                    (if(m.selected?.isNativePlaylist==true)"Playlist options" else "Album options") else null
            else -> sheet=null
        }
    }
    val editVisibility=remember { MutableTransitionState(editingHome) }
    editVisibility.targetState=editingHome
    val editLens=editVisibility.currentState || editVisibility.targetState
    var feedOrigin by remember { mutableStateOf(Offset.Zero) }
    var homeDrag by remember { mutableStateOf<HomeDragOverlay?>(null) }

    val uiPack = `in`.nishantapps.vesper.extensions.rememberUiPack()?.takeIf { it.enabled }?.pack
    val dragOverlay = homeDrag.takeIf { m.screen == Screen.HOME && homeEditing }
    val density = LocalDensity.current
    val dragInset = with(density) { HomeEditFrameInset.toPx() }
    val dragRect = dragOverlay?.bounds?.let { Rect(it.left+dragInset,it.top,it.right-dragInset,it.bottom) }
    val fullRefraction=m.backgroundPreferences.fullRefraction
    var sheetBackdropOrigin by remember { mutableStateOf(Offset.Zero) }
    val sheetBackdrop=rememberSheetBackdrop(modalBounds?.translate(-sheetBackdropOrigin),modalLens)
    val lensEffect = rememberGlassRefraction(
        navBounds?.takeIf { navLens }?.translate(-feedOrigin),
        miniBounds?.takeIf { miniLens }?.translate(-feedOrigin),
        headerBounds?.takeIf { headerLens }?.translate(-feedOrigin),
        dragRect?.translate(-feedOrigin),
        addWidgetBounds?.takeIf { editLens }?.translate(-feedOrigin),
        doneBounds?.takeIf { editLens }?.translate(-feedOrigin),
        null,
        fullRefraction && (headerLens || navLens || miniLens || editLens || dragRect != null),
        miniCornerRadius=effectiveMiniStyle.radius.dp
    )
    Box(Modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalTourRegistry provides tourRegistry) {
    SharedTransitionLayout(Modifier.fillMaxSize().then(if(tourTarget!=null)Modifier.clearAndSetSemantics{} else Modifier)
        .tourBackdrop(tourTarget)) {
    val playerShared=this
    Box(Modifier.fillMaxSize().then(if(adaptiveLayout.sharedBackdrop)Modifier else Modifier.background(Night))
        .onPreviewKeyEvent { activityTick++; navIdle = false; false }
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.any { it.pressed }
                        if (pressed != interacting) {
                            interacting = pressed
                            activityTick++
                            navIdle = false
                        }
                    }
                }
            } finally { interacting = false }
        }) {
        // A separate layer captures feed AND floating chrome. The sheet and its
        // scrim are siblings, so neither labels nor touch targets are blurred.
        Box(Modifier.fillMaxSize().onGloballyPositioned { sheetBackdropOrigin=it.positionInRoot() }
            .then(if(sheetBackdrop!=null)Modifier.graphicsLayer { renderEffect=sheetBackdrop } else Modifier)) {
        SharedTransitionLayout(Modifier.fillMaxSize().then(if(modalLens) Modifier.clearAndSetSemantics {} else Modifier)
            .onGloballyPositioned { if(fullRefraction)feedOrigin = it.positionInRoot() }
            .then(if(lensEffect != null) Modifier.graphicsLayer { renderEffect = lensEffect } else Modifier)) {
            Box(Modifier.fillMaxSize()) {
            if(!adaptiveLayout.sharedBackdrop)AppBackground(themeRecord,m.playing,m.youtubeAccountRevision,prepared,m.backgroundPreferences,
                motionEnabled=m.motionBackground,busy=scrolling || interacting,modifier=Modifier.fillMaxSize())
            AnimatedContent(targetState=m.screen,modifier=Modifier.fillMaxSize(),transitionSpec={
                if (initialState==Screen.LOADING && targetState==Screen.ALBUM) {
                    fadeIn(tween(630)) togetherWith fadeOut(tween(420,delayMillis=80))
                } else if(initialState==Screen.PLAYER) {
                    fadeIn(tween(380,delayMillis=30)) togetherWith
                        (slideOutVertically(tween(420,easing=FastOutSlowInEasing)){(it*.62f).toInt()}+
                            fadeOut(tween(300))+scaleOut(tween(420),targetScale=.88f))
                } else if(targetState==Screen.PLAYER) {
                    (slideInVertically(tween(420,easing=FastOutSlowInEasing)){(it*.42f).toInt()}+
                        fadeIn(tween(320))+scaleIn(tween(420),initialScale=.94f)) togetherWith fadeOut(tween(300))
                } else if(targetState==Screen.SETTINGS) {
                    (slideInHorizontally(tween(360,easing=FastOutSlowInEasing)){it/9}+
                        fadeIn(tween(260))+scaleIn(tween(360),initialScale=.99f)) togetherWith
                        (slideOutHorizontally(tween(300,easing=FastOutSlowInEasing)){-it/16}+fadeOut(tween(200)))
                } else if(initialState==Screen.SETTINGS) {
                    (slideInHorizontally(tween(340,easing=FastOutSlowInEasing)){-it/16}+fadeIn(tween(250))) togetherWith
                        (slideOutHorizontally(tween(310,easing=FastOutSlowInEasing)){it/9}+fadeOut(tween(210)))
                } else {
                    (fadeIn(tween(300,delayMillis=35))+scaleIn(tween(340),initialScale=.985f)) togetherWith
                        (fadeOut(tween(220))+scaleOut(tween(250),targetScale=1.014f))
                }
            },label="screen") { route ->
                val detail=route in listOf(Screen.LOADING,Screen.ALBUM,Screen.PLAYER)
                val backdrop=if(route==Screen.PLAYER)m.currentRecord ?:m.selected else m.selected
                val artHandoff=if(backdrop != null && (route==Screen.ALBUM||route==Screen.LOADING)) {
                    Modifier.sharedElement(
                        state=rememberSharedContentState(key="sleeve-${backdrop.id}"),
                        animatedVisibilityScope=this@AnimatedContent,
                        boundsTransform={ _,_->tween(630,easing=FastOutSlowInEasing) }
                    )
                } else Modifier
                AlbumBannerContrastScope(if(route==Screen.ALBUM)backdrop else null) {
                    // Album artwork stays visible, but fades into the shared fluid instead of
                    // replacing it with a separate opaque background.
                    if(route==Screen.ALBUM && backdrop != null) AlbumBackdrop(backdrop,artHandoff,transparentBody=true)
                    // The video draws behind all insets; its own controls and lyric
                    // text handle the cutout separately from the picture.
                    val fullscreenVideo=route==Screen.PLAYER && m.musicVideo.isOpen
                    Column(Modifier.fillMaxSize().then(if(fullscreenVideo)Modifier else
                        Modifier.windowInsetsPadding(when { detail -> WindowInsets.safeDrawing; route==Screen.SETTINGS -> settingsInsets; else -> feedInsets }))) {
                        Box(Modifier.weight(1f).then(if (!detail) Modifier.nestedScroll(headerScroll) else Modifier)) {
                            val nativeContent: @Composable () -> Unit = {
                            val customRoute = route.uiRoute()
                            if (uiPack != null && customRoute != null && customRoute in uiPack.screens &&
                                !(route == Screen.HOME && homeEditing)) {
                                val top = if (route == Screen.PLAYER) 0.dp else topClearance
                                val bottom = if (route == Screen.PLAYER || searchKeyboardVisible) 0.dp else chromeClearance
                                `in`.nishantapps.vesper.extensions.UiPackScreen(uiPack, customRoute, m, top, bottom)
                            } else when(route) {
                                Screen.HOME -> if (BuildConfig.VESPER_SDK_HOME && !homeEditing) {
                                    vesper.sdk.VesperSdkHome(m, topClearance, homeClearance) {
                                        vesper.ui.generated.SdkHome(arg_vesper = it)
                                    }
                                } else {
                                    HomeScreen(m,homeScroll,homeClearance,topClearance,homeEditing,{ homeEditing=it },{ homeDrag=it },homeViewport,homePicker,{homePicker=it},homeMenu,{homeMenu=it})
                                }
                                Screen.SEARCH -> SearchScreen(m,searchScroll,if(searchKeyboardVisible)0.dp else chromeClearance,topClearance)
                                Screen.LIBRARY -> LibraryScreen(m,libraryScroll,{sheet="Add to library"},chromeClearance,topClearance,
                                    onLayout={target->libraryLayoutTarget=target;sheet="Library layout"},
                                    clearHistory={sheet="Clear listening history"},
                                    refreshPlaylists={sheet="Sync playlists"},openMixes={sheet="Made for you"})
                                Screen.BROWSE -> BrowseScreen(m,browseScroll,chromeClearance,topClearance)
                                Screen.LOADING -> LoadingScreen(m,artHandoff)
                                Screen.ALBUM -> AlbumScreen(m,{ sheet=it },
                                    if(miniRecord != null) effectiveMiniStyle.albumClearance.dp else 0.dp,playlistSort)
                                Screen.PLAYER -> {
                                    val visibility=this@AnimatedContent
                                    val handoff=with(playerShared) {
                                        Modifier.sharedBounds(rememberSharedContentState("now-playing-artwork"),
                                            animatedVisibilityScope=visibility,
                                            boundsTransform={_,_->tween(460,easing=FastOutSlowInEasing)},
                                            resizeMode=SharedTransitionScope.ResizeMode.ScaleToBounds(),
                                            enter=fadeIn(tween(260)),exit=fadeOut(tween(260)))
                                    }
                                    val metadata=with(playerShared) {
                                        Modifier.sharedBounds(rememberSharedContentState("now-playing-metadata"),
                                            animatedVisibilityScope=visibility,
                                            boundsTransform={_,_->tween(460,easing=FastOutSlowInEasing)},
                                            resizeMode=SharedTransitionScope.ResizeMode.ScaleToBounds(),
                                            enter=fadeIn(tween(220)),exit=fadeOut(tween(220)))
                                    }
                                    PlayerScreen(m,more=::openPlayerSheet,artHandoff=handoff,metadataHandoff=metadata,qualitySheetOpen=sheet!=null || m.songMenu!=null || m.qualityDetails!=null)
                                }
                                Screen.SETTINGS -> SettingsScreen(m,settingsScrolls,topClearance,chromeClearance,
                                    currentCategory=settingsCategory,onCategory={settingsCategory=it},
                                    account={settingsCategory=SettingsCategory.YOUTUBE_ACCOUNT},
                                    customize={m.navigate(Screen.HOME);homeEditing=true},
                                    resetHome={confirmHomeReset=true},
                                    background={settingsCategory=SettingsCategory.BACKGROUND},
                                    openInsights={settingsCategory=SettingsCategory.INSIGHTS},
                                    playerAppearance={settingsCategory=SettingsCategory.PLAYER_LAYOUT},
                                    miniAppearance={settingsCategory=SettingsCategory.MINI_PLAYER_STYLE},
                                    lyricsAppearance={settingsCategory=SettingsCategory.LYRICS_APPEARANCE},
                                    replayTour={tour.replay();m.navigate(Screen.HOME)},
                                    checkUpdates={updates.check();settingsCategory=SettingsCategory.SOFTWARE_UPDATE},
                                    changelog={settingsCategory=SettingsCategory.CHANGELOG},
                                    playerSettings={settingsCategory=SettingsCategory.PLAYER_SETTINGS},
                                    downloads={if(FeatureFlags.DOWNLOADS)settingsCategory=SettingsCategory.DOWNLOADS},
                                    extensions={if(FeatureFlags.EXTENSIONS)settingsCategory=SettingsCategory.MANAGE_EXTENSIONS},
                                    appFont={settingsCategory=SettingsCategory.APP_FONT},
                                    language={settingsCategory=SettingsCategory.APP_LANGUAGE},
                                    feedback={settingsCategory=SettingsCategory.FEEDBACK},
                                    pageContent={page->
                                        val done:()->Unit={settingsCategory=settingsParent(page)}
                                        when(page) {
                                            SettingsCategory.APP_LANGUAGE -> LanguagePicker(asPage=true,onClose=done)
                                            SettingsCategory.APP_FONT -> GoogleFontPicker(asPage=true)
                                            SettingsCategory.PLAYER_LAYOUT -> PlayerLayoutOptions(m,asPage=true,onDone=done)
                                            SettingsCategory.MINI_PLAYER_STYLE -> MiniPlayerStyleOptions(m,asPage=true,onDone=done)
                                            SettingsCategory.LYRICS_APPEARANCE -> LyricsAppearanceOptions(m,asPage=true,onDone=done)
                                            SettingsCategory.BACKGROUND -> BackgroundSettings(m.backgroundPreferences,prepared?.pigment,asPage=true,
                                                onApply={m.updateBackgroundPreferences(it);done()})
                                            SettingsCategory.PLAYER_SETTINGS -> PlayerOptionsMenu(m,m.currentRecord?.let { q -> q.tracks.getOrNull(m.trackIndex)?.let{q.forQueueTrack(it)} },
                                                onOpen=::openPlayerSheet,onCover={chooseCover(it)})
                                            SettingsCategory.YOUTUBE_ACCOUNT -> YoutubeAccountSettingsPage(m,onLogin={showAccountLogin=true})
                                            SettingsCategory.DOWNLOADS -> if(FeatureFlags.DOWNLOADS)DownloadsManagerContent(m,
                                                onDownloadAudio={m.clearDownloadError();sheet="Download audio"},asPage=true)
                                            SettingsCategory.MANAGE_EXTENSIONS -> if(FeatureFlags.EXTENSIONS)ExtensionManagerContent(asPage=true)
                                            SettingsCategory.INSIGHTS -> InsightsContent(m.youtubeAccountRevision.toLong(),insightPeriod,
                                                {insightPeriod=it},{sheet="Clear insights"},asPage=true)
                                            SettingsCategory.SOFTWARE_UPDATE -> UpdateOptions(updates,onChangelog={settingsCategory=SettingsCategory.CHANGELOG},asPage=true,onDone=done)
                                            SettingsCategory.CHANGELOG -> ChangelogContent(asPage=true,onDone=done)
                                            SettingsCategory.FEEDBACK -> FeedbackSheet(feedbackPrompt,asPage=true,onClose=done)
                                            else -> Unit
                                        }
                                    })
                            }
                            }
                            val extensionRoute = route.name.lowercase()
                            val executable = executableExtensions.firstOrNull {
                                it.enabled && extensionRoute in it.manifest.screens
                            }
                            if (executable != null && route == m.screen && !(route == Screen.HOME && homeEditing)) {
                                `in`.nishantapps.vesper.extensions.ExecutableScreen(
                                    executable, extensionRoute, m,
                                    if (route == Screen.PLAYER) 0.dp else topClearance,
                                    if (route == Screen.PLAYER || searchKeyboardVisible) 0.dp else chromeClearance,
                                    ::openPlayerSheet, nativeContent,
                                    onCustomChrome = { custom ->
                                        if (custom) customChromeOwner = executable.manifest.id
                                        else if (customChromeOwner == executable.manifest.id) customChromeOwner = null
                                    }
                                )
                            } else nativeContent()

                        }
                    }
                }
            }
        }
        }
        dragOverlay?.let { lifted ->
            val rect=lifted.bounds
            // Root-space position matches the drag gesture and the glass shader.
            LiftedHomeShelf(lifted,m,lensEffect!=null,Modifier
                .offset { IntOffset(rect.left.roundToInt(),rect.top.roundToInt()) }
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .width(with(density){rect.width.toDp()})
                .height(with(density){rect.height.toDp()}))
        }
        // Independent overlay chrome: the feed never shrinks as the header or navigation hides.
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).then(if(modalLens) Modifier.clearAndSetSemantics {} else Modifier)) {
            AnimatedVisibility(headerVisibility, Modifier.align(Alignment.TopStart),
                enter=slideInVertically(tween(300,easing=FastOutSlowInEasing)) { -it } + fadeIn(tween(180)),
                exit=slideOutVertically(tween(240,easing=FastOutSlowInEasing)) { -it } + fadeOut(tween(170))) {
                Header(Modifier.padding(horizontal=8.dp,vertical=6.dp),
                    glass=glassHeader, backdropBlurred=headerLens && lensEffect != null && headerBounds != null) { headerBounds = it }
            }
            AnimatedVisibility(
                visible = mcpHostPage && showHeader,
                modifier = Modifier.align(Alignment.TopEnd).padding(start = 12.dp, end = 23.dp, top = 20.dp),
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(120))
            ) {
                val live = m.mcp.connected
                val tint = if (live) Color(0xff86c9a6) else Muted
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(6.dp).background(tint, CircleShape))
                    Icon(RecordIcons.Radio, if (live) stringResource(R.string.ui_mcp_connected) else stringResource(R.string.ui_mcp_reconnecting),
                        Modifier.size(22.dp), tint = tint)
                }
            }
            AnimatedVisibility(editVisibility,Modifier.align(Alignment.TopEnd).padding(horizontal=12.dp,vertical=10.dp),
                enter=slideInVertically(tween(300,easing=FastOutSlowInEasing)){-it}+fadeIn(tween(200)),
                exit=slideOutVertically(tween(240,easing=FastOutSlowInEasing)){-it}+fadeOut(tween(170))) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    HomeEditControl(RecordIcons.AddWidget,stringResource(R.string.ui_add_widgets),homePicker,
                        backdropBlurred=editLens && lensEffect!=null && addWidgetBounds!=null,
                        onBounds={ addWidgetBounds=it }) { homePicker=!homePicker }
                    HomeEditControl(RecordIcons.Done,stringResource(R.string.ui_finish_customizing),true,
                        backdropBlurred=editLens && lensEffect!=null && doneBounds!=null,
                        onBounds={ doneBounds=it }) { homePicker=false;homeEditing=false }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                val miniBottom by animateDpAsState(if(showNav) 0.dp else 16.dp,
                    tween(300,easing=FastOutSlowInEasing),label="mini player clearance")
                AnimatedVisibility(miniVisibility,
                    enter=slideInVertically(tween(320,easing=FastOutSlowInEasing)){it}+expandVertically(tween(300),expandFrom=Alignment.Top,clip=false)+fadeIn(tween(220)),
                    exit=slideOutVertically(tween(300,easing=FastOutSlowInEasing)){it}+shrinkVertically(tween(300),shrinkTowards=Alignment.Top,clip=false)+fadeOut(tween(200))) {
                    Box(Modifier.fillMaxWidth().padding(bottom=miniBottom)) {
                        val visibility=this@AnimatedVisibility
                        val handoff=with(playerShared) {
                            Modifier.sharedBounds(rememberSharedContentState("now-playing-artwork"),
                                animatedVisibilityScope=visibility,
                                boundsTransform={_,_->tween(460,easing=FastOutSlowInEasing)},
                                resizeMode=SharedTransitionScope.ResizeMode.ScaleToBounds(),
                                enter=fadeIn(tween(260)),exit=fadeOut(tween(260)))
                        }
                        val metadata=with(playerShared) {
                            Modifier.sharedBounds(rememberSharedContentState("now-playing-metadata"),
                                animatedVisibilityScope=visibility,
                                boundsTransform={_,_->tween(460,easing=FastOutSlowInEasing)},
                                resizeMode=SharedTransitionScope.ResizeMode.ScaleToBounds(),
                                enter=fadeIn(tween(220)),exit=fadeOut(tween(220)))
                        }
                        miniRecord?.let{ MiniPlayer(m,it,backdropBlurred=lensEffect != null && miniBounds != null,
                            artHandoff=handoff,metadataHandoff=metadata) { miniBounds = it } }
                    }
                }
                AnimatedVisibility(navVisibility,
                    enter=slideInVertically(tween(320,easing=FastOutSlowInEasing)) { it } +
                        expandVertically(tween(320,easing=FastOutSlowInEasing),expandFrom=Alignment.Top,clip=false) + fadeIn(tween(230)),
                    exit=slideOutVertically(tween(300,easing=FastOutSlowInEasing)) { it } +
                        shrinkVertically(tween(300,easing=FastOutSlowInEasing),shrinkTowards=Alignment.Top,clip=false) + fadeOut(tween(220))) {
                    Box(Modifier.fillMaxWidth(), contentAlignment=Alignment.Center) {
                        NavBar(m,m.screen,Modifier.padding(top=12.dp,bottom=14.dp),backdropBlurred=lensEffect != null && navBounds != null) { navBounds = it }
                    }
                }
            }
        }
        AnimatedVisibility(message!=null,Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=86.dp)) {
            Text(message.orEmpty(),Modifier.padding(horizontal=20.dp).frostedChrome(19,false).padding(16.dp),color=Ink,fontSize=13.sp)
        }
        }
        AnimatedVisibility(modalVisibility,Modifier.fillMaxSize(),
            enter=fadeIn(tween(240)),exit=fadeOut(tween(180))) {
            val blurred=sheetBackdrop!=null
            val bounds:(Rect)->Unit={modalBounds=it}
            val bottomAnimation=Modifier.animateEnterExit(
                enter=slideInVertically(tween(330,easing=FastOutSlowInEasing)){it},
                exit=slideOutVertically(tween(250,easing=FastOutSlowInEasing)){it})
            if(shownPopup=="login") {
                YouTubeLoginScreen(m) {
                    if (!m.youtubeAccountConnected) m.cancelYoutubeLogin()
                    showAccountLogin=false
                }
            } else VesperSheet(shownPopup ?: "sheet:Options",blurred,bounds,{dismissPopup()},bottomAnimation) { popup ->
            when(popup) {
                "reset" -> GlassConfirmContent(
                    title=stringResource(R.string.ui_reset_home_layout_6d6e2b685),
                    message=stringResource(R.string.ui_this_restores_default_layouts_and_hidden_shelves_your_saved_mu),
                    confirmText=stringResource(R.string.ui_reset),dismissText=stringResource(R.string.ui_cancel),
                    onDismiss={confirmHomeReset=false},
                    onConfirm={m.updateHomePreferences(HomePreferences());confirmHomeReset=false})
                "widgets" -> {
                    HomeWidgetPickerContent(m){homePicker=false}
                }
                "layout" -> (homeMenu ?: lastMenu)?.let { menu ->
                    homeSections(m).firstOrNull { it.homeKey()==menu.key }?.let { section ->
                        HomeLayoutPopupContent(m,section){homeMenu=null}
                    }
                }
                "quality-details" -> (m.qualityDetails ?: lastQuality)?.let{(track,profile)->
                    QualityDetailsContent(track,profile,m::closeQualityDetails,m.qualityDetailsLoading,m.qualityDetailsError,m::refreshQualityDetails)
                }
                "song-menu" -> (m.songMenu ?: lastSong)?.let { target ->
                    Box(Modifier.fillMaxWidth()) {
                        SongMenuContent(m,target,m::closeSongMenu,
                            onPlaylist={playlistSong=it;m.closeSongMenu();sheet="Add to playlist"},
                            onShareClip={clipSong=it;sharePosition=if(m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==it.tracks.firstOrNull()?.id)m.position else 0L;storyTarget=null;m.closeSongMenu();sheet="Share"})
                    }
                }
                "sheet:Add to library" -> LibraryAddContent(
                    onCreate={playlistSong=null;sheet="New playlist"},
                    onImportPlaylist={sheet=null;playlistImport.launch(arrayOf("*/*"))},
                    onUpload={sheet=null;audio.launch(arrayOf("audio/*"))},
                    onDownload={m.clearDownloadError();sheet="Download audio"},importBusy=m.playlistTransferBusy)
                "sheet:Share" -> clipSong?.let { song ->
                    SongShareSheet(song,sharePosition,onDismiss={sheet=null},onClip={target->
                        storyTarget=target;sheet="Share music clip"
                    })
                }
                "sheet:Download audio" -> if(FeatureFlags.DOWNLOADS)DownloadAudioContent(m) {sheet=null}
                "sheet:Feedback" -> FeedbackSheet(feedbackPrompt) { sheet=null }
                "sheet:Extensions" -> if (FeatureFlags.EXTENSIONS) ExtensionManagerContent()
                "sheet:Downloads" -> if(FeatureFlags.DOWNLOADS)DownloadsManagerContent(m,
                    onDownloadAudio={m.clearDownloadError();sheet="Download audio"},
                    onClose={sheet=null})
                "sheet:Add to playlist" -> playlistSong?.let { target ->
                    Box(Modifier.fillMaxWidth()) {
                        AddToPlaylistContent(m,target,onNew={sheet="New playlist"},onDone={sheet=null})
                    }
                }
                "sheet:New playlist" -> Box(Modifier.fillMaxWidth()) {
                    PlaylistEditor(m,song=playlistSong,onDone={id->
                        sheet=null
                        if(playlistSong==null)m.nativePlaylistRecords.firstOrNull { it.id==id }?.let(m::open)
                        playlistSong=null
                    },onCancel={sheet=null;playlistSong=null})
                }
                "sheet:Manage playlist songs" -> m.selected?.takeIf { it.isNativePlaylist }?.let { r ->
                    PlaylistManageContent(m,r,playlistSort,onSort={playlistSort=it},
                        onAdd={sheet="Playlist songs"},onDone={sheet=null})
                }
                "sheet:Playlist songs" -> m.selected?.takeIf { it.isNativePlaylist }?.let { r ->
                    Box(Modifier.fillMaxWidth()) {
                        QueueSongPicker(m,true,{sheet=null},playlistId=r.id)
                    }
                }
                "sheet:Album options", "sheet:Playlist options" -> m.selected?.let { r ->
                    CollectionOptionsSheet(m,r,playlistSort,onOpen={sheet=it},onClose={sheet=null},
                        onCover={sheet=null;chooseCover(r)})
                }
                "sheet:Collection sort" -> m.selected?.let { r ->
                    val optionsRoute=if(r.isNativePlaylist)"Playlist options" else "Album options"
                    SheetChoices(stringResource(R.string.ui_sort_collection),
                        PlaylistSort.entries.map { it.collectionLabel(r.isNativePlaylist) },
                        playlistSort.collectionLabel(r.isNativePlaylist),onChoose={label ->
                            PlaylistSort.entries.firstOrNull { it.collectionLabel(r.isNativePlaylist)==label }
                                ?.let { playlistSort=it }
                            sheet=optionsRoute
                        })
                }
                "sheet:Find in collection" -> m.selected?.let { r ->
                    CollectionFindSheet(m,r,playlistSort,onClose={sheet=null})
                }
                "sheet:Export playlist" -> m.selected?.takeIf { it.isNativePlaylist }?.let { r ->
                    Box(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).padding(bottom=22.dp),
                            verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Headline(stringResource(R.string.ui_export_playlist),28)
                            Text(stringResource(R.string.ui_vesper_json_stores_song_references_not_audio_files_or_account),color=Muted,fontSize=13.sp)
                            GlassActionButton(onClick={sheet=null;exportPlaylist(r,false)},enabled=!m.playlistTransferBusy,
                                modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_vesper_json_all_songs)) }
                            GlassActionButton(onClick={sheet=null;exportPlaylist(r,true)},enabled=r.hasRemoteTracks && !m.playlistTransferBusy,
                                modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_m3u_online_songs_only)) }
                        }
                    }
                }
                "sheet:Sync playlists" -> Box(Modifier.fillMaxWidth()) {
                    val scope=rememberCoroutineScope()
                    Column(Modifier.fillMaxWidth().heightIn(max=440.dp).padding(horizontal=22.dp).padding(bottom=22.dp)) {
                        Headline(stringResource(R.string.ui_youtube_music_playlists),26)
                        Text(stringResource(R.string.ui_refresh_your_saved_playlists_sync_a_playlist_to_create_or_upda),color=Muted,fontSize=13.sp)
                        if(!m.youtubeAccountConnected)GlassActionButton(onClick={sheet="YouTube Music account"}){Text(stringResource(R.string.ui_connect_account))}
                        else {
                            GlassActionButton(enabled=!m.remoteLikedPlaylistsLoading,onClick={scope.launch { m.loadLikedPlaylists() }}) { Text(stringResource(R.string.ui_refresh_library)) }
                            if(m.remoteLikedPlaylistsLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if(m.playlistSyncBusy)Text(stringResource(R.string.ui_syncing_playlist),color=Muted,fontSize=12.sp)
                            if(m.remoteLikedPlaylistsFailed)Text(stringResource(R.string.ui_couldn_t_refresh_playlists_try_again),color=Muted,fontSize=12.sp)
                            LazyColumn(Modifier.heightIn(max=280.dp)) {
                                items(m.remoteLikedPlaylists,key={it.id}) { r ->
                                    Row(Modifier.fillMaxWidth().padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Cover(r,Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                                        Text(r.title,Modifier.weight(1f).padding(horizontal=10.dp),color=Ink,maxLines=2)
                                        GlassActionButton(onClick={m.syncYoutubePlaylist(r)},enabled=!m.playlistSyncBusy){Text(stringResource(R.string.ui_sync))}
                                    }
                                }
                            }
                        }
                    }
                }
                "sheet:Edit playlist" -> m.nativePlaylists.firstOrNull { it.id==m.selected?.id }?.let { p ->
                    Box(Modifier.fillMaxWidth()) {
                        PlaylistEditor(m,existing=p,onDone={sheet=null},onCancel={sheet=null})
                    }
                }
                "sheet:Delete playlist" -> m.selected?.takeIf { it.isNativePlaylist }?.let { r ->
                    GlassConfirmContent(title=stringResource(R.string.ui_delete_playlist),message=stringResource(R.string.ui_delete_value_your_songs_and_current_queue_will_not_be_deleted , (r.title).toString()),
                        confirmText=stringResource(R.string.ui_delete),dismissText=stringResource(R.string.ui_cancel),
                        onDismiss={sheet=null},onConfirm={sheet=null;m.deletePlaylist(r.id)})
                }
                "sheet:Queue" -> Box(Modifier.fillMaxWidth()) {
                    EditableQueue(m)
                }
                "sheet:Insights" -> InsightsContent(m.youtubeAccountRevision.toLong(),insightPeriod,{insightPeriod=it},{sheet="Clear insights"})
                "sheet:Made for you" -> MixesContent(m,onMix={chosenMix=it;sheet="Personal mix"})
                "sheet:Personal mix" -> chosenMix?.let { mix ->
                    MixDetailContent(mix,onPlay={index->sheet=null;m.play(mix,index)},onSave={m.saveMix(mix)},
                        onBack={sheet="Made for you"})
                }
                "sheet:Clear insights" -> GlassConfirmContent(
                    title=stringResource(R.string.ui_clear_listening_insights),message=stringResource(R.string.ui_remove_the_listening_statistics_for_this_account_on_this_devic),
                    confirmText=stringResource(R.string.ui_clear),dismissText=stringResource(R.string.ui_cancel),onDismiss={sheet=if(m.screen==Screen.SETTINGS && settingsCategory==SettingsCategory.INSIGHTS)null else "Insights"},onConfirm={
                        val scope=playbackScope(context)
                        insightScope.launch {
                            val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching { InsightsStore.get(context).clear(scope) }
                            }
                            m.message=if(result.isSuccess)appText(R.string.ui_insights_cleared) else appText(R.string.ui_couldn_t_clear_insights)
                            sheet=if(m.screen==Screen.SETTINGS && settingsCategory==SettingsCategory.INSIGHTS)null else "Insights"
                        }
                    })
                "sheet:Clear listening history" -> GlassConfirmContent(
                    title=stringResource(R.string.ui_clear_listening_history),message=stringResource(R.string.ui_remove_your_recent_listening_history_from_vesper_on_this_devic),
                    confirmText=stringResource(R.string.ui_clear),dismissText=stringResource(R.string.ui_cancel),
                    onDismiss={sheet=null},onConfirm={m.clearListeningHistory();sheet=null})
                "sheet:Software update" -> UpdateOptions(updates,onChangelog={sheet="Changelog"}){sheet=null}
                "sheet:Changelog" -> ChangelogContent {sheet=null}
                "sheet:What's new" -> {
                    LaunchedEffect(Unit) { releasePrefs.edit().putString("seen_version",BuildConfig.VERSION_NAME).apply() }
                    ChangelogContent(previousVersion=previousVersion,automatic=true){sheet=null}
                }
                "sheet:Playback quality" -> lastPlaybackFormat?.let { format ->
                    PlaybackQualityContent(format,
                        onClose={sheet=null},onChoose={ quality ->
                            if(ActiveAudioQuality.current.value?.trackId==format.trackId)
                                m.selectStreamingQuality(quality)
                        })
                }
                "sheet:App font" -> GoogleFontPicker()
                "sheet:App language" -> LanguagePicker {sheet=null}
                "sheet:Player layout" -> PlayerLayoutOptions(m) {sheet=null}
                "sheet:Mini-player style" -> MiniPlayerStyleOptions(m) {sheet=null}
                "sheet:Lyrics appearance" -> LyricsAppearanceOptions(m) {sheet=null}
                "sheet:Cast" -> CastSheet {sheet=null}
                "sheet:Background" -> Box(Modifier.fillMaxWidth()) {
                    BackgroundSettings(m.backgroundPreferences,prepared?.pigment,
                        onApply={m.updateBackgroundPreferences(it);sheet=null})
                }
                "sheet:Library layout" -> Box(Modifier.fillMaxWidth()) {
                    LayoutChoiceContent(libraryLayoutTarget.label,m.libraryViews.choice(libraryLayoutTarget),
                        onChoose={choice->m.updateLibraryLayout(libraryLayoutTarget,choice);sheet=null},
                        onDismiss={sheet=null},
                        description=if(libraryLayoutTarget==LibraryLayoutTarget.ALL)
                            stringResource(R.string.ui_choose_a_layout_for_all_sections_except_dated_history) else stringResource(R.string.ui_choose_a_layout_for_this_section))
                }
                else -> if(popup.startsWith("sheet:")) {
                    val name=popup.removePrefix("sheet:")
                    val r=if(m.screen==Screen.PLAYER)m.currentRecord?.let { q -> q.tracks.getOrNull(m.trackIndex)?.let { t -> q.forQueueTrack(t) } } ?:m.selected else m.selected
                    Box(Modifier.fillMaxWidth()) {
                        key(name) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Headline(if(name=="Share music clip")stringResource(R.string.ui_create_clip) else name,28)
                    when(name) {
                        "YouTube Music account" -> YoutubeAccountSettingsPage(m,onLogin={sheet=null;showAccountLogin=true})
                        "Share music clip" -> clipSong?.let { song ->
                            ShareClipContent(m,song,storyTarget)
                        }
                        "Player settings" -> PlayerOptionsMenu(m,m.currentRecord?.let { q -> q.tracks.getOrNull(m.trackIndex)?.let { q.forQueueTrack(it) } },onOpen=::openPlayerSheet,onCover={chooseCover(it);sheet=null})
                        "Related music" -> {
                            m.remoteRelatedRecords.forEach { item ->
                                RecordRow(item,item.artist,{sheet=null;m.open(item)})
                            }
                        }
                        "Saved records" -> {
                            val saved=m.records.filter { it.id in m.liked }
                            if(saved.isEmpty()) Text(stringResource(R.string.ui_no_saved_records_yet),color=Muted)
                            saved.forEach { record -> RecordRow(record,stringResource(R.string.ui_saved_record),{ sheet=null;m.open(record) }) }
                        }
                        else -> if(r != null) {
                            Text(r.title+stringResource(R.string.ui_symbol)+r.artist,color=Muted)
                            if(r.isGeneratedMix)GlassActionButton(onClick={m.saveMix(r);sheet=null}){Text(stringResource(R.string.ui_save_as_playlist))}
                            if(!r.isGeneratedMix && (name=="Album options" || r.remoteKind==`in`.nishantapps.vesper.data.catalog.YouTubeKind.ARTIST))
                                GlassActionButton(onClick={m.toggleSpeedDial(r);sheet=null}){Text(if(m.isPinned(r))stringResource(R.string.ui_remove_from_speed_dial) else stringResource(R.string.ui_pin_to_speed_dial))}
                            if(!r.isGeneratedMix)GlassActionButton(onClick={m.toggleLike(r);sheet=null}){Text(if(r.id in m.liked)stringResource(R.string.ui_remove_from_your_shelf) else stringResource(R.string.ui_save_to_your_shelf))}
                        }
                    }
                }
                        }
                    }
                }
            }
        }
        }
        // Registered after child screen handlers: a modal always owns the Back action.
        BackHandler(modalLens) { dismissPopup(returnToParent=true) }
    }
    }
    }
    // The overlay is a sibling above the recorded/blurred app layer.
    if(tourTarget!=null)TourOverlay(tour,tourTarget)
    BackHandler(tour.group!=null){tour.skip()}
    }
}
