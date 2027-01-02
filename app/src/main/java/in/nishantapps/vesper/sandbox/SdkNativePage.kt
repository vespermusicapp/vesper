package `in`.nishantapps.vesper.sandbox

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import `in`.nishantapps.vesper.ui.navigation.VesperWordmarkEmblem
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.updates.UpdateController
import `in`.nishantapps.vesper.extensions.ExtensionManagerContent
import `in`.nishantapps.vesper.integration.mcp.McpSettings
import `in`.nishantapps.vesper.integration.mcp.McpDisconnectAction
import `in`.nishantapps.vesper.playback.insights.*
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.ui.insights.InsightsContent
import `in`.nishantapps.vesper.ui.library.DeviceMusicControls
import `in`.nishantapps.vesper.ui.player.share.ShareClipContent
import `in`.nishantapps.vesper.ui.settings.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vesper.sdk.HostSurface

internal fun nativeSurfaceAvailable(surface: HostSurface, room: RoomModel): Boolean =
    surface.advanced && when (surface) {
        // Retain the wire enum values. Current packs render their own appearance and audio controls.
        HostSurface.PLAYER_LAYOUT, HostSurface.MINI_PLAYER_LAYOUT, HostSurface.EQUALIZER,
        HostSurface.BACKGROUND, HostSurface.LYRICS_APPEARANCE -> false
        HostSurface.EXTENSIONS -> FeatureFlags.EXTENSIONS
        HostSurface.SHARE_CURRENT -> room.currentRecord?.tracks?.getOrNull(room.trackIndex) != null
        else -> true
    }

@StringRes
internal fun nativeSurfaceTitle(surface: HostSurface): Int = when (surface) {
    HostSurface.BACKGROUND -> R.string.pack_native_background
    HostSurface.FONTS -> R.string.pack_native_fonts
    HostSurface.LANGUAGE -> R.string.pack_native_language
    HostSurface.PLAYER_LAYOUT -> R.string.pack_native_player_layout
    HostSurface.MINI_PLAYER_LAYOUT -> R.string.pack_native_mini_layout
    HostSurface.LYRICS_APPEARANCE -> R.string.pack_native_lyrics
    HostSurface.INTEGRATIONS -> R.string.pack_native_integrations
    HostSurface.MCP -> R.string.pack_native_mcp
    HostSurface.INSIGHTS -> R.string.pack_native_insights
    HostSurface.BACKUP -> R.string.pack_native_backup
    HostSurface.UPDATES -> R.string.pack_native_updates
    HostSurface.CHANGELOG -> R.string.pack_native_changelog
    HostSurface.FEEDBACK -> R.string.pack_native_feedback
    HostSurface.EXTENSIONS -> R.string.pack_native_extensions
    HostSurface.DEVICE_MUSIC -> R.string.pack_native_device
    HostSurface.SHARE_CURRENT -> R.string.pack_native_share
    HostSurface.PLAYLIST_TOOLS -> R.string.pack_native_playlist_tools
    HostSurface.EQUALIZER -> R.string.pack_native_equalizer
    HostSurface.CORE_PREFERENCES -> R.string.pack_native_core_preferences
    else -> R.string.pack_native_confirm_title
}

/** These pages are entirely host-owned. The worker receives no input, screen data, account
 * material, credentials, file URI, permission result or integration state from this route. */
@Composable
internal fun SdkNativePage(initial: HostSurface, room: RoomModel, updates: UpdateController, branded: Boolean = false, done: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var page by remember(initial) { mutableStateOf(initial) }
    var discord by remember(initial) { mutableStateOf(false) }
    var clearInsights by remember { mutableStateOf(false) }
    var period by remember { mutableStateOf(InsightPeriod.WEEK) }
    var insightError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun back() {
        if (discord) discord = false
        else if (page != initial) page = initial
        else done()
    }
    BackHandler { back() }
    val ownScroll = page in setOf(
        HostSurface.INSIGHTS, HostSurface.EXTENSIONS, HostSurface.FONTS, HostSurface.LANGUAGE,
        HostSurface.UPDATES, HostSurface.CHANGELOG, HostSurface.FEEDBACK)
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 8.dp)) {
        if (branded) {
            if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 640) {
                Row(Modifier.padding(top = 42.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    VesperWordmarkEmblem(Modifier.size(36.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.ui_vesper), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::back) { Icon(`in`.nishantapps.vesper.ui.components.RecordIcons.Back, stringResource(R.string.pack_back)) }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(stringResource(R.string.ui_account), fontSize = 12.sp,
                        color = LocalContentColor.current.copy(alpha = .72f))
                    Text(stringResource(nativeSurfaceTitle(page)), fontSize = 30.sp,
                        lineHeight = 34.sp, letterSpacing = (-.8).sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            TextButton(onClick = ::back) { Text(stringResource(R.string.pack_back)) }
            Text(stringResource(nativeSurfaceTitle(page)), style = MaterialTheme.typography.headlineMedium)
        }
        Spacer(Modifier.height(12.dp))
        if (!nativeSurfaceAvailable(page, room)) {
            Text(stringResource(R.string.pack_native_unavailable))
        } else key(page) {
            Column(Modifier.weight(1f).fillMaxWidth().then(if (ownScroll) Modifier else Modifier.verticalScroll(rememberScrollState())),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (page) {
                    HostSurface.FONTS -> GoogleFontPicker(asPage = true)
                    HostSurface.LANGUAGE -> LanguagePicker(asPage = true, onClose = done)
                    HostSurface.INTEGRATIONS -> {
                        val allowed = observeDiscordDetailsAccess()
                        LaunchedEffect(allowed) { if (!allowed) discord = false }
                        if (discord && allowed) DiscordRichPresenceSection(room)
                        else IntegrationsDirectory(onOpenDiscord = { discord = true })
                    }
                    HostSurface.MCP -> {
                        if (room.mcp.active) McpDisconnectAction(room.mcp)
                        McpSettings(room.mcp)
                    }
                    HostSurface.INSIGHTS -> {
                        if (insightError) Text(stringResource(R.string.ui_couldn_t_clear_insights), color = MaterialTheme.colorScheme.error)
                        InsightsContent(room.youtubeAccountRevision.toLong(), period, { period = it },
                            { clearInsights = true }, asPage = true)
                    }
                    HostSurface.BACKUP -> BackupSettingsPanel(room)
                    HostSurface.UPDATES -> UpdateOptions(updates, onChangelog = { page = HostSurface.CHANGELOG },
                        asPage = true, onDone = done)
                    HostSurface.CHANGELOG -> ChangelogContent(asPage = true, onDone = done)
                    HostSurface.FEEDBACK -> {
                        val prompt = remember(context) { FeedbackPrompt(context) }
                        FeedbackSheet(prompt, asPage = true, onClose = done)
                    }
                    HostSurface.EXTENSIONS -> if (FeatureFlags.EXTENSIONS) ExtensionManagerContent(asPage = true)
                    HostSurface.DEVICE_MUSIC -> DeviceMusicControls(room)
                    HostSurface.PLAYLIST_TOOLS -> SdkPlaylistTools(room)
                    HostSurface.CORE_PREFERENCES -> CorePreferencesPanel()
                    HostSurface.SHARE_CURRENT -> {
                        val item = room.currentRecord?.let { r -> r.tracks.getOrNull(room.trackIndex)?.let { r.forQueueTrack(it) } }
                        if (item != null) key(item.id) { ShareClipContent(room, item) }
                        else Text(stringResource(R.string.pack_native_unavailable))
                    }
                    else -> Text(stringResource(R.string.pack_native_unavailable))
                }
            }
        }
    }
    if (clearInsights) AlertDialog(onDismissRequest = { clearInsights = false },
        title = { Text(stringResource(R.string.ui_clear_listening_insights)) },
        text = { Text(stringResource(R.string.ui_remove_the_listening_statistics_for_this_account_on_this_devic)) },
        confirmButton = { TextButton({
            clearInsights = false
            val accountScope = playbackScope(context)
            scope.launch {
                insightError = withContext(Dispatchers.IO) {
                    runCatching { InsightsStore.get(context).clear(accountScope) }.isFailure
                }
            }
        }) { Text(stringResource(R.string.ui_clear)) } },
        dismissButton = { TextButton({ clearInsights = false }) { Text(stringResource(R.string.pack_cancel)) } })
}
