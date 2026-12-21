package `in`.nishantapps.vesper.extensions

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal data class ReviewedUiPack(val pack: UiPack, val bytes: ByteArray, val enabled: Boolean = false)

internal object UiPackStore {
    private val mutex = Mutex()
    private var loaded = false
    private val current = MutableStateFlow<ReviewedUiPack?>(null)
    val state = current.asStateFlow()

    private fun storage(context: Context) = AtomicFile(File(context.noBackupFilesDir, "vesper_ui_pack"))

    private fun load(context: Context) {
        if (loaded) return
        val file = storage(context)
        current.value = if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) {
            runCatching {
                file.openRead().use { input ->
                    val enabled = input.read()
                    require(enabled in 0..1)
                    review(input.readUiPackBytes(UI_PACK_LIMIT)).copy(enabled = enabled == 1)
                }
            }.getOrNull()
        } else null
        loaded = true
    }

    suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock { load(context) }
    }

    private fun review(bytes: ByteArray) = ReviewedUiPack(UiPackCodec.decode(bytes), bytes)

    suspend fun preview(context: Context, uri: Uri?) = withContext(Dispatchers.IO) {
        val bytes = if (uri == null) {
            context.assets.open("extensions/afterglow.zip").use { it.readUiPackBytes(UI_PACK_LIMIT) }
        } else {
            require(uri.scheme == "content") { "Choose a ZIP from Android's document picker." }
            context.contentResolver.openInputStream(uri)?.use { it.readUiPackBytes(UI_PACK_LIMIT) }
                ?: throw IllegalArgumentException("The extension ZIP could not be opened.")
        }
        review(bytes)
    }

    private suspend fun change(context: Context, transform: (ReviewedUiPack?) -> ReviewedUiPack?) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                load(context)
                val next = transform(current.value)
                val file = storage(context)
                if (next == null) file.delete() else {
                    val out = file.startWrite()
                    try {
                        out.write(if (next.enabled) 1 else 0)
                        out.write(next.bytes)
                        file.finishWrite(out)
                    } catch (failure: Exception) {
                        file.failWrite(out)
                        throw failure
                    }
                }
                current.value = next
            }
        }

    suspend fun install(context: Context, pack: ReviewedUiPack) = change(context) { pack.copy(enabled = false) }
    suspend fun setEnabled(context: Context, enabled: Boolean) = change(context) { it?.copy(enabled = enabled) }
    suspend fun remove(context: Context) = change(context) { null }
}

@Composable
internal fun rememberUiPack(): ReviewedUiPack? {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(context) { UiPackStore.initialize(context) }
    val active by UiPackStore.state.collectAsState()
    return active
}

@Composable
internal fun UiPackControls() {
    val context = LocalContext.current.applicationContext
    val installed = rememberUiPack()
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<ReviewedUiPack?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            error = null
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = if (failure is IllegalArgumentException) failure.message
                    else "Vesper could not read or save that UI pack."
            } finally {
                busy = false
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run { pending = UiPackStore.preview(context, uri) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Screen extensions")
        Row {
            TextButton(onClick = { pick.launch(arrayOf("application/zip", "application/octet-stream")) },
                enabled = !busy && pending == null) { Text("Import UI ZIP") }
            TextButton(onClick = { run { pending = UiPackStore.preview(context, null) } },
                enabled = !busy && pending == null) { Text("Try Afterglow") }
        }
        pending?.let { candidate ->
            Text(candidate.pack.name + " · " + candidate.pack.version)
            Text("Screens: " + candidate.pack.screens.keys.joinToString { it.name.lowercase() })
            candidate.pack.permissions.forEach { permission -> Text(uiPackPermissions.getValue(permission)) }
            Row {
                TextButton(onClick = { pending = null }, enabled = !busy) { Text("Cancel") }
                TextButton(onClick = {
                    run {
                        UiPackStore.install(context, candidate)
                        pending = null
                    }
                }, enabled = !busy) { Text(if (installed == null) "Approve and install" else "Approve and replace") }
            }
        }
        installed?.let { pack ->
            Text(pack.pack.name + if (pack.enabled) " · Enabled" else " · Disabled")
            Row {
                TextButton(onClick = { run { UiPackStore.setEnabled(context, !pack.enabled) } },
                    enabled = !busy && pending == null) { Text(if (pack.enabled) "Restore built-in screens" else "Enable") }
                TextButton(onClick = { run { UiPackStore.remove(context) } },
                    enabled = !busy && pending == null) { Text("Remove UI pack") }
            }
        }
        error?.let { Text(it) }
    }
}
