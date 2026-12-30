package `in`.nishantapps.vesper.sandbox

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.account.YouTubeLoginScreen
import `in`.nishantapps.vesper.ui.settings.YoutubeAccountSettingsPage
import kotlinx.coroutines.*
import vesper.sdk.Capability
import vesper.sdk.HostSurface
import vesper.sdk.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import android.animation.ValueAnimator
import androidx.compose.ui.platform.LocalConfiguration

internal val LocalPackPlayer = staticCompositionLocalOf<vesper.sdk.PlayerApi> { error("No active pack session") }
private fun countKey(name: String) = "download-count-" + catalog.getValue(name)

private enum class Stage { WELCOME, PICK, LOAD, ACTIVE, ACCOUNT, LOGIN, CAST, ADVANCED }
private data class Request(val name: String, val download: Boolean)

@Composable
internal fun CoreEntry(room: RoomModel, updates: `in`.nishantapps.vesper.data.updates.UpdateController, pickPack: Boolean, picked: () -> Unit, openPlayer: Boolean, consumed: () -> Unit, packFullscreenChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("vesper-packs", Context.MODE_PRIVATE) }
    val initial = remember { prefs.getString("active", null)?.takeIf { it != LOCAL_ORIGINAL_SDK && catalog.containsKey(it) } }
    val interrupted = remember { prefs.contains("starting") }
    var stage by remember { mutableStateOf(when {
        !prefs.getBoolean("introduced", false) -> Stage.WELCOME
        initial == null || interrupted -> Stage.PICK
        else -> Stage.LOAD
    }) }
    var request by remember { mutableStateOf(if (stage == Stage.LOAD) Request(initial!!, false) else null) }
    var frame by remember { mutableStateOf<NowPlaying?>(null) }
    var document by remember { mutableStateOf<UiDocument?>(null) }
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val safeInsets = WindowInsets.safeDrawing
    fun dpInset(px: Int) = with(density) { px.toDp().value.toInt().coerceIn(0, 512) }
    val left = dpInset(safeInsets.getLeft(density, direction))
    val right = dpInset(safeInsets.getRight(density, direction))
    val environment = UiEnvironment(configuration.screenWidthDp.coerceIn(1, 2048),
        configuration.screenHeightDp.coerceIn(1, 2048), true,
        configuration.locales[0].toLanguageTag(), !ValueAnimator.areAnimatorsEnabled(),
        UiInsets(if (direction == LayoutDirection.Ltr) left else right,
            dpInset(safeInsets.getTop(density)), if (direction == LayoutDirection.Ltr) right else left,
            dpInset(safeInsets.getBottom(density))), configuration.fontScale.coerceIn(.5f, 3f),
        UiPresentation(player = UiPlayerLayout.valueOf(room.playerLayout.name),
            mini = UiMiniLayout.valueOf(room.miniPlayerStyle.name),
            lyricFont = UiFont.valueOf(room.lyricsAppearance.font.name),
            lyricSize = room.lyricsAppearance.size,
            lyricAlign = when (room.lyricsAppearance.alignment.name) {
                "CENTER" -> UiTextAlign.CENTER; "END" -> UiTextAlign.END
                "AUTO" -> if (room.playerLayout.name == "IMMERSIVE") UiTextAlign.CENTER else UiTextAlign.START
                else -> UiTextAlign.START
            }, lyricHighlight = room.lyricsAppearance.highlight.argb,
            lyricArtworkHighlight = room.lyricsAppearance.highlight.name == "ARTWORK",
            lyricBlurDp = room.lyricsAppearance.blur,
            showTranslation = room.lyricsAppearance.showTranslation,
            showRomanization = room.lyricsAppearance.showRomanization,
            lyricBackground = room.lyricsAppearance.showBackground,
            nativeExtensionsAvailable = `in`.nishantapps.vesper.core.model.FeatureFlags.EXTENSIONS))
    var connection by remember { mutableStateOf<PackConnection?>(null) }
    val fullscreen = stage == Stage.ACTIVE && document?.chrome == UiChrome.IMMERSIVE
    val latestFullscreenChanged by rememberUpdatedState(packFullscreenChanged)
    fun hasVideo(node: UiNode): Boolean = node.kind == UiKind.VIDEO_SURFACE || node.children.any(::hasVideo)
    val sdkVideoVisible = stage == Stage.ACTIVE && document?.root?.let(::hasVideo) == true
    var hadSdkVideo by remember { mutableStateOf(false) }
    LaunchedEffect(fullscreen) { latestFullscreenChanged(fullscreen) }
    LaunchedEffect(connection, environment) { connection?.updateEnvironment(environment) }
    LaunchedEffect(sdkVideoVisible) {
        room.setSdkVideoSurfaceVisible(sdkVideoVisible)
        if (!sdkVideoVisible && hadSdkVideo && room.videoModeSelected) room.closeMusicVideo()
        hadSdkVideo = sdkVideoVisible
    }
    DisposableEffect(Unit) {
        onDispose { latestFullscreenChanged(false); room.setSdkVideoSurfaceVisible(false) }
    }
    var error by remember { mutableIntStateOf(if (interrupted) R.string.pack_recovery else 0) }
    var importing by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var accountOrigin by remember { mutableStateOf(Stage.PICK) }
    var hostPickerBusy by remember { mutableStateOf(false) }
    var requestedNative by remember { mutableStateOf<HostSurface?>(null) }
    var activeNative by remember { mutableStateOf<HostSurface?>(null) }
    var nativeRequestAt by remember { mutableLongStateOf(-10_000L) }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        hostPickerBusy = false
        if (uri != null) room.importAudio(uri)
    }
    val playlistPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        hostPickerBusy = false
        if (uri != null) room.importPlaylistFile(uri)
    }
    fun hostSurface(surface: vesper.sdk.HostSurface): Boolean {
        if (stage != Stage.ACTIVE || connection == null || hostPickerBusy || requestedNative != null) return false
        if (surface.advanced) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!nativeSurfaceAvailable(surface, room) || now - nativeRequestAt < 1500L) return false
            nativeRequestAt = now
            // A worker may request navigation but cannot accept this trusted confirmation.
            requestedNative = surface
            return true
        }
        when (surface) {
            vesper.sdk.HostSurface.ACCOUNT -> { accountOrigin = Stage.ACTIVE; stage = Stage.ACCOUNT }
            vesper.sdk.HostSurface.CAST -> stage = Stage.CAST
            vesper.sdk.HostSurface.IMPORT_AUDIO -> {
                hostPickerBusy = true
                try { audioPicker.launch(arrayOf("audio/*")) }
                catch (_: Exception) { hostPickerBusy = false; return false }
            }
            vesper.sdk.HostSurface.IMPORT_PLAYLIST -> {
                hostPickerBusy = true
                try { playlistPicker.launch(arrayOf("*/*")) }
                catch (_: Exception) { hostPickerBusy = false; return false }
            }
            vesper.sdk.HostSurface.UI_PACKS -> stage = Stage.PICK
            else -> return false
        }
        return true
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try {
                val name = withContext(Dispatchers.IO) { importPack(context, uri) }
                error = 0
                stage = Stage.LOAD
                request = Request(name, false)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { error = R.string.pack_import_error }
            finally { importing = false }
        }
    }

    fun reset(reason: Int) {
        requestedNative = null
        activeNative = null
        connection?.close()
        connection = null
        frame = null
        document = null
        request = null
        prefs.edit().remove("starting").remove("active").apply()
        error = reason
        refresh++
        stage = Stage.PICK
    }
    DisposableEffect(Unit) {
        onDispose {
            connection?.close()
            prefs.edit().remove("starting").apply()
        }
    }
    LaunchedEffect(pickPack) {
        if (pickPack) {
            requestedNative = null
            activeNative = null
            if (stage != Stage.WELCOME) {
                if (stage == Stage.LOAD) reset(0)
                stage = Stage.PICK
                refresh++
            }
            picked()
        }
    }
    LaunchedEffect(request) {
        val next = request ?: return@LaunchedEffect
        requestedNative = null
        activeNative = null
        if (connection != null && room.videoModeSelected) room.closeMusicVideo()
        connection?.close()
        connection = null
        frame = null
        document = null
        val bytes = try {
            withContext(Dispatchers.IO) { loadPack(context, next.name, next.download) }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            reset(if (next.download) R.string.pack_download_error else R.string.pack_recovery)
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) { prefs.edit().putString("starting", next.name).commit() }
        val grants = if (next.name in sdkUiPacks) sdkPackGrants.getValue(catalog.getValue(next.name)).toMutableSet()
            else mutableSetOf(Capability.PLAYER_READ, Capability.PLAYER_CONTROL)
        if (next.name == "Orbit" && prefs.getBoolean(countKey(next.name), false)) {
            grants.add(Capability.DOWNLOAD_READ)
        }
        var prepared: PackVisualAssets? = null
        val assets = try {
            if (next.name in sdkUiPacks) withContext(Dispatchers.IO) {
                PackVisualAssets.prepare(context, verifiedPack(next.name, bytes)).also { prepared = it }
            } else PackVisualAssets.EMPTY
        } catch (cancel: CancellationException) { prepared?.close(); throw cancel }
        catch (_: Exception) { prepared?.close(); reset(R.string.pack_recovery); return@LaunchedEffect }
        val storage = try {
            if (next.name in sdkUiPacks) openPackStorage(context, next.name) else null
        } catch (_: Exception) { assets.close(); reset(R.string.pack_recovery); return@LaunchedEffect }
        val worker = PackConnection(context, next.name, bytes, room.openSdkSession(grants, ::hostSurface, storage), onFrame = {
            frame = it
            if (stage == Stage.LOAD) stage = Stage.ACTIVE
        }, onError = { reset(R.string.pack_recovery) }, environment = environment,
            onDocument = {
                document = it
                if (stage == Stage.LOAD) stage = Stage.ACTIVE
            }, assets = assets)
        connection = worker
        worker.start()
        delay(10000)
        if (frame == null && document == null && worker === connection) reset(R.string.pack_recovery)
    }
    val activeName = frame?.name ?: if (document != null) request?.name else null
    LaunchedEffect(activeName) {
        val active = activeName ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val saved = withContext(Dispatchers.IO) {
            prefs.edit().putString("active", active).remove("starting").commit()
        }
        if (!saved) {
            reset(R.string.pack_recovery)
            return@LaunchedEffect
        }
        room.markStartupHomeDrawn()
        android.util.Log.i("VesperPacks", "Activated verified pack $active")
    }
    val available = frame
    val packState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize()) {
        val gate = remember { `in`.nishantapps.vesper.data.monochrome.MonochromeSessions.of(context) }
        `in`.nishantapps.vesper.ui.components.MonochromeChallengeHost(gate,
            Modifier.align(Alignment.BottomCenter).padding(bottom=96.dp))
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFFCCB4),
        onPrimary = Color(0xFF301E18), surface = Color(0xFF151416))) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().then(if (fullscreen) Modifier else Modifier.safeDrawingPadding()).imePadding()) {
                when (stage) {
                    Stage.WELCOME -> Welcome {
                        prefs.edit().putBoolean("introduced", true).apply()
                        stage = Stage.PICK
                    }
                    Stage.LOAD -> {
                        BackHandler { reset(0) }
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.pack_opening, request?.name.orEmpty()), Modifier.padding(20.dp))
                            TextButton({ reset(0) }) { Text(stringResource(R.string.pack_cancel)) }
                        }
                    }
                    Stage.PICK -> {
                        BackHandler(activeName != null && !importing) { stage = Stage.ACTIVE }
                        PackPicker(activeName, error, refresh, importing,
                            changeGrant = { name, allow ->
                                prefs.edit().putBoolean(countKey(name), allow).apply()
                                if (activeName == name) reset(0) else refresh++
                            },
                            choose = { name ->
                                prefs.edit().remove("standalone-original").remove("standalone-ui-package").apply()
                                if (activeName == name) stage = Stage.ACTIVE
                                else {
                                    error = 0
                                    stage = Stage.LOAD
                                    request = Request(name, true)
                                }
                            },
                            remove = { name ->
                                val file = packFile(context, name)
                                if (!file.exists() || file.delete()) {
                                    prefs.edit().remove(countKey(name)).apply()
                                    if (name == activeName || prefs.getString("active", null) == name) reset(0)
                                    clearPackStorage(context, name)
                                    refresh++
                                } else error = R.string.pack_remove_error
                            },
                            openStandalone = { packageName ->
                                if (launchStandaloneUi(context, packageName, rememberSelection = true)) {
                                    reset(0)
                                    true
                                } else false
                            },
                            local = { picker.launch(arrayOf("*/*")) },
                            account = { accountOrigin = Stage.PICK; stage = Stage.ACCOUNT })
                    }
                    Stage.ACTIVE -> if (document != null && connection != null) {
                        val worker = checkNotNull(connection)
                        val activeDocument = checkNotNull(document)
                        SdkVisualEffects(room, activeDocument, environment.reducedMotion) { backdrop, refraction ->
                            SdkDocumentScreen(activeDocument, worker.sdk, worker.assets, environment.reducedMotion,
                                renderVideo = { node, modifier -> SdkVideoView(room, node, modifier) },
                                renderVinyl = { node, modifier, change ->
                                    SdkVinylView(room, node, modifier, environment.reducedMotion, change)
                                }, backdrop = backdrop, refraction = refraction, send = worker::event, openPicker = {
                                    requestedNative = null
                                    refresh++
                                    stage = Stage.PICK
                                })
                        }
                        LaunchedEffect(openPlayer, worker) { if (openPlayer) { worker.openPlayer(); consumed() } }
                    } else if (available != null) packState.SaveableStateProvider(available.name) {
                        CompositionLocalProvider(LocalPackPlayer provides checkNotNull(connection).player) {
                            PackScreens(available, room, openPlayer, consumed) {
                                refresh++
                                stage = Stage.PICK
                            }
                        }
                    }
                    Stage.ACCOUNT -> {
                        BackHandler { stage = accountOrigin }
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
                            TextButton({ stage = accountOrigin }) { Text(stringResource(R.string.pack_back)) }
                            YoutubeAccountSettingsPage(room) { stage = Stage.LOGIN }
                        }
                    }
                    Stage.LOGIN -> YouTubeLoginScreen(room) { stage = Stage.ACCOUNT }
                    Stage.ADVANCED -> {
                        val surface = activeNative
                        if (surface != null) SdkNativePage(surface, room, updates, done = {
                            activeNative = null
                            stage = Stage.ACTIVE
                        })
                    }
                    Stage.CAST -> {
                        BackHandler { stage = Stage.ACTIVE }
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
                            TextButton({ stage = Stage.ACTIVE }) { Text(stringResource(R.string.pack_back)) }
                            `in`.nishantapps.vesper.ui.player.CastSheet { stage = Stage.ACTIVE }
                        }
                    }
                }
                requestedNative?.takeIf { stage == Stage.ACTIVE }?.let { pending ->
                    AlertDialog(onDismissRequest = { requestedNative = null },
                        title = { Text(stringResource(R.string.pack_native_confirm_title)) },
                        text = { Text(stringResource(R.string.pack_native_confirm_detail, stringResource(nativeSurfaceTitle(pending)))) },
                        confirmButton = { TextButton(onClick = {
                            requestedNative = null
                            if (stage == Stage.ACTIVE && nativeSurfaceAvailable(pending, room)) {
                                activeNative = pending
                                stage = Stage.ADVANCED
                            }
                        }) { Text(stringResource(R.string.pack_native_open)) } },
                        dismissButton = { TextButton({ requestedNative = null }) { Text(stringResource(R.string.pack_cancel)) } })
                }
            }
        }
    }
}

@Composable
private fun Welcome(next: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF422D2A), Color(0xFF121115))))
        .verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.Center) {
        Text("VESPER", letterSpacing = 4.sp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(40.dp))
        Text(stringResource(R.string.pack_intro), fontSize = 39.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.pack_intro_detail), Modifier.padding(vertical = 24.dp), lineHeight = 24.sp)
        Button(next, Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(stringResource(R.string.pack_choose)) }
    }
}

@Composable
private fun PackPicker(active: String?, error: Int, refresh: Int, importing: Boolean,
    changeGrant: (String, Boolean) -> Unit, choose: (String) -> Unit, remove: (String) -> Unit, openStandalone: (String) -> Boolean, local: () -> Unit, account: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var confirm by rememberSaveable { mutableStateOf<String?>(null) }
    var installed by remember(refresh) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(refresh) {
        installed = withContext(Dispatchers.IO) {
            catalog.keys.filter { runCatching { readPack(context, it) }.isSuccess }.toSet()
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.pack_heading), fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.pack_hint))
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        var standaloneError by remember { mutableStateOf(false) }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Color(0xFFFFCCB4).copy(alpha = .10f)) {
            Column(Modifier.padding(18.dp)) {
                Text(stringResource(R.string.pack_standalone_original), color = Color(0xFFFFCCB4),
                    fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.pack_standalone_original_detail), Modifier.padding(vertical = 8.dp))
                if (standaloneError) Text(stringResource(R.string.pack_standalone_original_missing), color = MaterialTheme.colorScheme.error)
                Button(onClick = { standaloneError = !openStandalone(vesper.sdk.StandaloneUiProtocol.ORIGINAL_PACKAGE) }, enabled = !importing) {
                    Text(stringResource(R.string.pack_standalone_original_open))
                }
            }
        }
        var materialError by remember { mutableStateOf(false) }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Color(0xFFFFBE9C).copy(alpha = .12f)) {
            Column(Modifier.padding(18.dp)) {
                Text(stringResource(R.string.pack_standalone_material), color = Color(0xFFFFBE9C),
                    fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.pack_standalone_material_detail), Modifier.padding(vertical = 8.dp))
                if (materialError) Text(stringResource(R.string.pack_standalone_material_missing), color = MaterialTheme.colorScheme.error)
                Button(onClick = { materialError = !openStandalone(vesper.sdk.StandaloneUiProtocol.MATERIAL_PACKAGE) }, enabled = !importing) {
                    Text(stringResource(R.string.pack_standalone_material_open))
                }
            }
        }
        // The old document archive is a development fallback, not the standalone Original UI.
        catalog.keys.filterNot { it == LOCAL_ORIGINAL_SDK }.forEach { name ->
            val (description, color) = when (name) {
                LOCAL_ORIGINAL_SDK -> R.string.pack_original_sdk to Color(0xFFFFCCB4)
                "Orbit" -> R.string.pack_orbit to Color(0xFFC5B9FF)
                else -> R.string.pack_paper to Color(0xFFFFF5E7)
            }
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = color.copy(alpha = .10f)) {
                Column(Modifier.padding(18.dp)) {
                    Text(if (name == LOCAL_ORIGINAL_SDK) stringResource(R.string.pack_original_sdk_name) else name, color = color, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(description), Modifier.padding(vertical = 8.dp), fontSize = 14.sp)
                    if (name == "Orbit") {
                        val enabled = remember(refresh) {
                            context.getSharedPreferences("vesper-packs", Context.MODE_PRIVATE)
                                .getBoolean(countKey(name), false)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.pack_download_count), Modifier.weight(1f))
                            Switch(enabled, { changeGrant(name, it) }, enabled = !importing)
                        }
                    }
                    Row {
                        Button({ if (name == LOCAL_ORIGINAL_SDK && name !in installed) local() else choose(name) }, enabled = !importing) {
                            Text(stringResource(when {
                                name == active -> R.string.pack_resume
                                name in installed -> R.string.pack_use
                                name == LOCAL_ORIGINAL_SDK -> R.string.pack_import
                                else -> R.string.pack_download
                            }))
                        }
                        if (name in installed) TextButton({ confirm = name }, enabled = !importing) {
                            Text(stringResource(R.string.pack_remove))
                        }
                    }
                }
            }
        }
        OutlinedButton(local, Modifier.fillMaxWidth(), enabled = !importing) { Text(stringResource(R.string.pack_import)) }
        TextButton(account, enabled = !importing) { Text(stringResource(R.string.pack_account)) }
    }
    confirm?.let { name ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.pack_remove_title, name)) },
            text = { Text(stringResource(R.string.pack_remove_detail)) },
            confirmButton = { TextButton({ confirm = null; remove(name) }) { Text(stringResource(R.string.pack_remove)) } },
            dismissButton = { TextButton({ confirm = null }) { Text(stringResource(R.string.pack_cancel)) } })
    }
}

/** The extension requests a rectangle. Only Core owns or attaches the decoder. */
@Composable
private fun SdkVideoView(room: RoomModel, node: UiNode, modifier: Modifier) {
    BoxWithConstraints(modifier.defaultMinSize(120.dp, 68.dp).background(Color.Black)) {
        if (room.videoModeSelected || room.musicVideo.visualPlayer != null) {
            val ratio = room.musicVideo.aspectRatio.coerceIn(.4f, 2.6f)
            val fittedWidth = minOf(maxWidth, maxHeight * ratio)
            val fittedHeight = fittedWidth / ratio
            val crop = node.style.fit == UiFit.CROP
            `in`.nishantapps.vesper.ui.player.MusicVideoSurface(
                room.musicVideo, room.playing, active = true, corner = node.style.cornerDp.dp,
                modifier = if (crop) Modifier.fillMaxSize() else Modifier.align(Alignment.Center).size(fittedWidth, fittedHeight),
                cropToFill = crop, retainVisual = true
            )
        }
    }
}
