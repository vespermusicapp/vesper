package `in`.nishantapps.vesper.sandbox

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.state.RoomModel

/** User chooses a native playlist and a file in trusted host UI. Never returns URIs or files to a pack. */
@Composable
internal fun SdkPlaylistTools(room: RoomModel) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    val selected = room.nativePlaylistRecords.firstOrNull { it.id == selectedId }
    var pendingId by remember { mutableStateOf<String?>(null) }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val record = room.nativePlaylistRecords.firstOrNull { it.id == pendingId }
        pendingId = null
        if (record != null && uri != null) room.setCover(record, uri)
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val id = pendingId
        pendingId = null
        if (id != null && uri != null && room.nativePlaylistRecords.any { it.id == id }) room.exportPlaylistFile(id, uri)
    }
    val exportM3u = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        val id = pendingId
        pendingId = null
        if (id != null && uri != null && room.nativePlaylistRecords.any { it.id == id }) room.exportPlaylistFile(id, uri, true)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (room.nativePlaylistRecords.isEmpty()) Text(stringResource(R.string.pack_native_playlist_none))
        room.nativePlaylistRecords.forEach { playlist ->
            OutlinedButton({ selectedId = playlist.id }, Modifier.fillMaxWidth(), enabled = pendingId == null) {
                Text(if (selectedId == playlist.id) "✓ " + playlist.title else playlist.title)
            }
        }
        if (selected != null) {
            val safeTitle = selected.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").take(70).ifBlank { "playlist" }
            Button({ pendingId = selected.id; try { coverPicker.launch(arrayOf("image/*")) }
                catch (_: Exception) { pendingId = null } }, Modifier.fillMaxWidth(), enabled = pendingId == null) {
                Text(stringResource(R.string.pack_native_playlist_cover))
            }
            OutlinedButton({ pendingId = selected.id; try { exportJson.launch("$safeTitle.vesper.json") }
                catch (_: Exception) { pendingId = null } }, Modifier.fillMaxWidth(), enabled = pendingId == null) {
                Text(stringResource(R.string.pack_native_playlist_export_json))
            }
            OutlinedButton({ pendingId = selected.id; try { exportM3u.launch("$safeTitle.m3u") }
                catch (_: Exception) { pendingId = null } }, Modifier.fillMaxWidth(), enabled = pendingId == null) {
                Text(stringResource(R.string.pack_native_playlist_export_m3u))
            }
        }
    }
}
