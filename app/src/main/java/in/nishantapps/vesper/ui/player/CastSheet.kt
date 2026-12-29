package `in`.nishantapps.vesper.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.playback.CastOutputController
import `in`.nishantapps.vesper.playback.cast.GoogleCastPlayback
import `in`.nishantapps.vesper.ui.components.*

@Composable
internal fun CastSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val controller = remember(context) { CastOutputController(context.applicationContext) }
    DisposableEffect(controller) {
        controller.start()
        GoogleCastPlayback.startDiscovery(context)
        onDispose { controller.stop(); GoogleCastPlayback.stopDiscovery() }
    }
    val routes by controller.routes.collectAsState()
    val cast by GoogleCastPlayback.state.collectAsState()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CastSection(stringResource(R.string.cast_google))
        if (!cast.eligible && !cast.casting && !cast.loading && cast.connected == null && cast.youtubeVideoId != null) {
            CastOption(RecordIcons.YouTube, stringResource(R.string.cast_open_youtube_music),
                stringResource(R.string.cast_youtube_handoff_description)) {
                if (GoogleCastPlayback.openYouTubeMusic(context)) onDismiss()
            }
            CastHint(stringResource(R.string.cast_streaming_output_hint))
        } else if (cast.initializing) {
            CastHint(stringResource(R.string.cast_searching))
        } else if (!cast.available) {
            CastHint(stringResource(R.string.cast_unavailable))
        } else {
            if (cast.connected == null) {
                if (cast.devices.isEmpty()) CastHint(stringResource(R.string.cast_searching))
                cast.devices.forEach { route ->
                    CastOption(RecordIcons.Cast, route.name, stringResource(R.string.cast_connect)) {
                        GoogleCastPlayback.connect(route)
                    }
                }
            } else {
                CastOption(RecordIcons.CastConnected, cast.connected.orEmpty(),
                    stringResource(R.string.cast_disconnect), selected = true) { GoogleCastPlayback.disconnect() }
                when {
                    cast.loading -> CastHint(stringResource(R.string.cast_loading))
                    cast.casting -> {
                        CastOption(if (cast.playing) RecordIcons.Pause else RecordIcons.Play,
                            stringResource(if (cast.playing) R.string.cast_pause else R.string.cast_resume),
                            stringResource(R.string.cast_remote_control)) { GoogleCastPlayback.togglePlayback() }
                        if (cast.duration > 0) {
                            GlassSlider(
                                value = (cast.position.toFloat() / cast.duration).coerceIn(0f, 1f),
                                onValueChange = { GoogleCastPlayback.seek((it * cast.duration).toLong()) },
                                description = stringResource(R.string.cast_seek)
                            )
                        }
                    }
                    cast.eligible -> {
                        CastOption(RecordIcons.Cast, stringResource(R.string.cast_current_track),
                            stringResource(if (cast.youtubeVideoId != null)
                                R.string.cast_current_track_streaming_description
                            else R.string.cast_current_track_description)) { GoogleCastPlayback.castCurrent() }
                        if (cast.youtubeVideoId != null) {
                            CastOption(RecordIcons.YouTube, stringResource(R.string.cast_open_youtube_music),
                                stringResource(R.string.cast_youtube_handoff_description)) {
                                if (GoogleCastPlayback.openYouTubeMusic(context)) onDismiss()
                            }
                        }
                    }
                    else -> {
                        CastHint(stringResource(R.string.cast_local_only))
                        if (cast.youtubeVideoId != null) {
                            CastOption(RecordIcons.YouTube, stringResource(R.string.cast_open_youtube_music),
                                stringResource(R.string.cast_youtube_handoff_description)) {
                                if (GoogleCastPlayback.openYouTubeMusic(context)) onDismiss()
                            }
                        }
                    }
                }
            }
        }
        when (cast.message) {
            "handoff" -> CastHint(stringResource(R.string.cast_handoff_failed))
            "connection" -> CastHint(stringResource(R.string.cast_connection_failed))
            "source" -> CastHint(stringResource(R.string.cast_source_failed))
            "load" -> CastHint(stringResource(R.string.cast_load_failed))
            "sabr" -> CastHint(stringResource(R.string.cast_stream_unsupported))
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.copy(alpha = .08f)))
        CastSection(stringResource(R.string.cast_system_output))
        routes.forEach { route ->
            CastOption(
                if (route.isSelected) RecordIcons.CastConnected else RecordIcons.Cast,
                route.name, route.description, route.isSelected
            ) {
                if (cast.casting || cast.loading) GoogleCastPlayback.disconnect()
                if (route.isDefault) controller.disconnectToPhone() else controller.selectRoute(route)
            }
        }
        CastOption(RecordIcons.Cast, stringResource(R.string.cast_wireless_display),
            stringResource(R.string.cast_system_settings)) {
            controller.openSystemCastSettings()
            onDismiss()
        }
        routes.firstOrNull { it.isSelected }?.let { route ->
            if (!cast.casting && route.maxVolume > 0) {
                Text(stringResource(R.string.cast_volume), color = Muted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                GlassSlider(
                    value = (route.volume.toFloat() / route.maxVolume).coerceIn(0f, 1f),
                    onValueChange = { controller.setVolume(route, it) },
                    description = stringResource(R.string.cast_volume)
                )
            }
        }
    }
}

@Composable
private fun CastSection(title: String) {
    Text(title, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
}

@Composable
private fun CastHint(text: String) {
    Text(text, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
}

@Composable
private fun CastOption(icon: ImageVector, title: String, subtitle: String, selected: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(23.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Muted, fontSize = 12.sp)
        }
        Icon(if (selected) RecordIcons.CastConnected else RecordIcons.Chevron, null,
            tint = if (selected) Accent else Muted, modifier = Modifier.size(18.dp))
    }
}
