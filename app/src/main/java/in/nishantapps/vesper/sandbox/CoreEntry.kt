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

private enum class Stage { WELCOME, PICK, LOAD, ACTIVE, ACCOUNT, LOGIN }
private data class Request(val name: String, val download: Boolean)

@Composable
internal fun CoreEntry(room: RoomModel, openPlayer: Boolean, consumed: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("vesper-packs", Context.MODE_PRIVATE) }
    val initial = remember { prefs.getString("active", null)?.takeIf(catalog::containsKey) }
    val interrupted = remember { prefs.contains("starting") }
    var stage by remember { mutableStateOf(when {
        !prefs.getBoolean("introduced", false) -> Stage.WELCOME
        initial == null || interrupted -> Stage.PICK
        else -> Stage.LOAD
    }) }
    var request by remember { mutableStateOf(if (stage == Stage.LOAD) Request(initial!!, false) else null) }
    var frame by remember { mutableStateOf<NowPlaying?>(null) }
    var connection by remember { mutableStateOf<PackConnection?>(null) }
    var error by remember { mutableIntStateOf(if (interrupted) R.string.pack_recovery else 0) }
    var importing by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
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
        connection?.close()
        connection = null
        frame = null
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
    LaunchedEffect(request) {
        val next = request ?: return@LaunchedEffect
        connection?.close()
        connection = null
        frame = null
        val bytes = try {
            withContext(Dispatchers.IO) { loadPack(context, next.name, next.download) }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            reset(if (next.download) R.string.pack_download_error else R.string.pack_recovery)
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) { prefs.edit().putString("starting", next.name).commit() }
        val worker = PackConnection(context, next.name, bytes, onFrame = {
            frame = it
            if (stage == Stage.LOAD) stage = Stage.ACTIVE
        }, onError = { reset(R.string.pack_recovery) })
        connection = worker
        worker.update(room.playing, room.currentRecord != null)
        worker.start()
        delay(10000)
        if (frame == null && worker === connection) reset(R.string.pack_recovery)
    }
    LaunchedEffect(room.playing, room.currentRecord != null, connection) {
        connection?.update(room.playing, room.currentRecord != null)
    }
    LaunchedEffect(frame?.name) {
        val active = frame?.name ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        prefs.edit().putString("active", active).remove("starting").apply()
        room.markStartupHomeDrawn()
        android.util.Log.i("VesperPacks", "Activated verified pack $active")
    }
    val available = frame
    val packState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFFCCB4),
        onPrimary = Color(0xFF301E18), surface = Color(0xFF151416))) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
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
                        BackHandler(available != null && !importing) { stage = Stage.ACTIVE }
                        PackPicker(available?.name, error, refresh, importing,
                            choose = { name ->
                                if (available?.name == name) stage = Stage.ACTIVE
                                else {
                                    error = 0
                                    stage = Stage.LOAD
                                    request = Request(name, true)
                                }
                            },
                            remove = { name ->
                                val file = packFile(context, name)
                                if (!file.exists() || file.delete()) {
                                    if (name == available?.name || prefs.getString("active", null) == name) reset(0)
                                    refresh++
                                } else error = R.string.pack_remove_error
                            },
                            local = { picker.launch(arrayOf("*/*")) },
                            account = { stage = Stage.ACCOUNT })
                    }
                    Stage.ACTIVE -> if (available != null) packState.SaveableStateProvider(available.name) {
                        PackScreens(available, room, openPlayer, consumed) {
                            refresh++
                            stage = Stage.PICK
                        }
                    }
                    Stage.ACCOUNT -> {
                        BackHandler { stage = Stage.PICK }
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
                            TextButton({ stage = Stage.PICK }) { Text(stringResource(R.string.pack_back)) }
                            YoutubeAccountSettingsPage(room) { stage = Stage.LOGIN }
                        }
                    }
                    Stage.LOGIN -> YouTubeLoginScreen(room) { stage = Stage.ACCOUNT }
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
    choose: (String) -> Unit, remove: (String) -> Unit, local: () -> Unit, account: () -> Unit) {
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
        catalog.keys.forEach { name ->
            val (description, color) = when (name) {
                "Original" -> R.string.pack_original to Color(0xFFFFCCB4)
                "Orbit" -> R.string.pack_orbit to Color(0xFFC5B9FF)
                else -> R.string.pack_paper to Color(0xFFFFF5E7)
            }
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = color.copy(alpha = .10f)) {
                Column(Modifier.padding(18.dp)) {
                    Text(name, color = color, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(description), Modifier.padding(vertical = 8.dp), fontSize = 14.sp)
                    Row {
                        Button({ choose(name) }, enabled = !importing) {
                            Text(stringResource(when {
                                name == active -> R.string.pack_resume
                                name in installed -> R.string.pack_use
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
