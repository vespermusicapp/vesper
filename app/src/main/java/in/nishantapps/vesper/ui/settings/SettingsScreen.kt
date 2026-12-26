package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.ui.localization.uiText

import `in`.nishantapps.vesper.ui.localization.appText

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.res.stringResource
import `in`.nishantapps.vesper.ui.localization.*


import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.R
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import `in`.nishantapps.vesper.playback.SharedAudioCache
import `in`.nishantapps.vesper.playback.AudioCacheStats
import `in`.nishantapps.vesper.playback.AUDIO_CACHE_LIMITS
import `in`.nishantapps.vesper.playback.bufferingPreferences
import `in`.nishantapps.vesper.playback.ADAPTIVE_BUFFERING_KEY
import `in`.nishantapps.vesper.playback.DATA_SAVER_KEY
import `in`.nishantapps.vesper.playback.DATA_SAVER_LOW_KEY
import `in`.nishantapps.vesper.playback.NETWORK_RECOVERY_KEY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.downloads.formatBytes
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.PlayerGesture

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.shape.CircleShape
import `in`.nishantapps.vesper.integration.discord.DiscordPresencePreferences
import `in`.nishantapps.vesper.integration.discord.publicDiscordArtwork
import `in`.nishantapps.vesper.integration.discord.loadDiscordAvatar
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.platform.LocalDensity
import `in`.nishantapps.vesper.ui.theme.LocalAppFont
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.vector.ImageVector
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SettingsScreen(
    m:RoomModel, scrolls:Map<SettingsCategory?,ScrollState>, topClearance:Dp,bottomClearance:Dp,
    currentCategory:SettingsCategory?,onCategory:(SettingsCategory?)->Unit,
    account:()->Unit,customize:()->Unit,playback:()->Unit,resetHome:()->Unit,background:()->Unit,openInsights:()->Unit,playerAppearance:()->Unit,miniAppearance:()->Unit,lyricsAppearance:()->Unit,replayTour:()->Unit,checkUpdates:()->Unit,changelog:()->Unit,playerSettings:()->Unit,downloads:()->Unit,extensions:()->Unit,appFont:()->Unit,language:()->Unit,feedback:()->Unit
) {
    val options=m.homePreferences
    val holder=rememberSaveableStateHolder()
    var query by rememberSaveable { mutableStateOf("") }
    val detail:@Composable (SettingsCategory)->Unit = { category ->
            when(category) {
        SettingsCategory.ACCOUNT -> {
            SettingsGroup(stringResource(R.string.ui_connected_services)) {
            val info=m.youtubeAccountInfo
            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).glass(26),contentAlignment=Alignment.Center) {
                    ProviderIcon(Source.YOUTUBE,Modifier.size(27.dp))
                }
                Column(Modifier.weight(1f).padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(if(m.youtubeAccountConnected) info?.name ?: m.youtubeAccountName ?: stringResource(R.string.ui_youtube_music_8f8af6c32)
                        else stringResource(R.string.ui_youtube_music_8f8af6c32),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(m.youtubeAccountConnected) {
                        info?.email?.takeIf { it.isNotBlank() }?.let {
                            Text(it,color=Muted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        info?.channelHandle?.takeIf { it.isNotBlank() }?.let {
                            Text(it,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    Text(uiText(when {
                        m.youtubeAccountBusy -> stringResource(R.string.ui_checking_account)
                        m.youtubeAccountConnected -> stringResource(R.string.ui_connected)
                        m.youtubeAccountSaved -> stringResource(R.string.ui_saved_account_reconnect_if_needed)
                        else -> stringResource(R.string.ui_not_connected)
                    }),color=if(m.youtubeAccountConnected)Accent else Muted,fontSize=12.sp)
                }
            }
            SettingsDivider()
            SettingsLink(if(m.youtubeAccountSaved || m.youtubeAccountConnected)stringResource(R.string.ui_manage_account) else stringResource(R.string.ui_sign_in),
                stringResource(R.string.ui_youtube_music_8f8af6c32),account)
            }
            if (BuildConfig.DISCORD_PRESENCE_AVAILABLE) {
                SettingsGroup(stringResource(R.string.ui_account_integrations_group)) {
                    SettingsLink(stringResource(R.string.ui_integrations),
                        stringResource(R.string.ui_account_integrations_subtitle)) {
                        onCategory(SettingsCategory.DISCORD)
                    }
                }
            }
        }
        SettingsCategory.CUSTOMIZATION -> {
        SettingsGroup(stringResource(R.string.ui_home)) {
            SettingsLink(stringResource(R.string.ui_customize_home),stringResource(R.string.ui_reorder_shelves_change_layouts_and_manage_widgets),customize)
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_compact_cards),stringResource(R.string.ui_fit_more_artwork_on_screen),options.compact) {
                m.updateHomePreferences(m.homePreferences.copy(compact=it))
            }
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_artist_names_and_subtitles),stringResource(R.string.ui_show_secondary_text_on_home),options.showSubtitles) {
                m.updateHomePreferences(m.homePreferences.copy(showSubtitles=it))
            }
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_play_buttons),stringResource(R.string.ui_show_quick_playback_controls_on_cards),options.showPlayButtons) {
                m.updateHomePreferences(m.homePreferences.copy(showPlayButtons=it))
            }
            SettingsDivider()
            SettingsLink(stringResource(R.string.ui_reset_home_layout),stringResource(R.string.ui_restore_the_default_shelf_order_and_visibility),resetHome)
        }
        SettingsGroup(stringResource(R.string.ui_player_gestures)) {
            PlayerGesture.entries.forEachIndexed { i,gesture ->
                if(i>0)SettingsDivider()
                SettingsToggle(gesture.label,gesture.detail,m.playerGestures.enabled(gesture)) {
                    m.updatePlayerGesture(gesture,it)
                }
            }
        }
        }
        SettingsCategory.APPEARANCE -> {
        SettingsGroup(stringResource(R.string.ui_language)) {
            val context=LocalContext.current
            val selected=AppLanguages.selected(context)
            SettingsLink(stringResource(R.string.ui_app_language),selected.nativeName,language)
        }
        SettingsGroup(stringResource(R.string.ui_typography)) {
            val font by `in`.nishantapps.vesper.data.fonts.GoogleFontStore.active.collectAsState()
            SettingsLink(stringResource(R.string.ui_app_font),font?.name ?: stringResource(R.string.ui_system_default),appFont)
        }
        SettingsGroup(stringResource(R.string.ui_player_background)) {
            SettingsLink(stringResource(R.string.ui_player_settings),stringResource(R.string.ui_player_appearance_and_additional_controls),playerSettings)
            SettingsDivider()
            SettingsLink(stringResource(R.string.ui_player_layout),m.playerLayout.label,playerAppearance)
            SettingsDivider()
            SettingsLink(stringResource(R.string.ui_mini_player_style),m.miniPlayerStyle.label,miniAppearance)
            SettingsDivider()
            SettingsLink(stringResource(R.string.ui_lyrics_appearance),stringResource(R.string.ui_font_size_alignment_blur_and_highlight),lyricsAppearance)
            SettingsDivider()
            SettingsLink(stringResource(R.string.ui_background),m.backgroundPreferences.mode.label,background)
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_motion_reactive_fluid),stringResource(R.string.ui_respond_to_the_movement_of_your_phone),m.motionBackground,m::updateMotionBackground)
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_auto_hide_navigation),stringResource(R.string.ui_hide_the_navigation_after_5_seconds_of_inactivity_while_playing),
                m.hideIdleNavigation,m::updateHideIdleNavigation)
        }
        }
        SettingsCategory.PLAYBACK -> {
        SettingsGroup(stringResource(R.string.ui_audio)) {
            SettingsLink(stringResource(R.string.ui_playback_settings),stringResource(R.string.ui_quality_equalizer_stereo_balance_and_playback_controls),playback)
            SettingsDivider()
            val context=LocalContext.current.applicationContext
            val prefs=remember(context){bufferingPreferences(context)}
            var adaptive by remember{mutableStateOf(prefs.getBoolean(ADAPTIVE_BUFFERING_KEY,true))}
            SettingsToggle(stringResource(R.string.ui_adaptive_buffering),stringResource(R.string.ui_adjust_buffering_and_preload_to_connection_quality),adaptive){value->
                adaptive=value
                prefs.edit().putBoolean(ADAPTIVE_BUFFERING_KEY,value).apply()
            }
            SettingsDivider()
            var recovery by remember{mutableStateOf(prefs.getBoolean(NETWORK_RECOVERY_KEY,true))}
            SettingsToggle(stringResource(R.string.ui_automatic_network_recovery),stringResource(R.string.ui_retry_interrupted_streams_when_the_connection_returns),recovery){value->
                recovery=value
                prefs.edit().putBoolean(NETWORK_RECOVERY_KEY,value).apply()
            }
        }
        SettingsGroup(stringResource(R.string.ui_mobile_data)) {
            val context=LocalContext.current.applicationContext
            val prefs=remember(context){bufferingPreferences(context)}
            var saver by remember{mutableStateOf(prefs.getBoolean(DATA_SAVER_KEY,false))}
            var low by remember{mutableStateOf(prefs.getBoolean(DATA_SAVER_LOW_KEY,true))}
            SettingsToggle(stringResource(R.string.ui_data_saver),stringResource(R.string.ui_on_metered_networks_defer_new_automatic_downloads_and_lossless),saver){value->
                saver=value
                prefs.edit().putBoolean(DATA_SAVER_KEY,value).apply()
                `in`.nishantapps.vesper.data.downloads.DownloadQueue.start(context)
            }
            if(saver) {
                SettingsDivider()
                SettingsToggle(stringResource(R.string.ui_lower_streaming_quality),stringResource(R.string.ui_use_lower_quality_for_newly_prepared_tracks_manual_choices_sti),low){value->
                    low=value
                    prefs.edit().putBoolean(DATA_SAVER_LOW_KEY,value).apply()
                }
            }
        }
        }
        SettingsCategory.STORAGE -> {
        SettingsGroup(stringResource(R.string.ui_backup_restore)) {
            BackupSettingsPanel(m)
        }
        AudioCacheSettings()
        SettingsGroup(stringResource(R.string.ui_downloads)) {
            SettingsLink(stringResource(R.string.ui_manage_downloads),
                m.downloadedRecords.size.toString()+stringResource(R.string.ui_saved_3494a2be6)+formatBytes(m.downloadStorage.total),downloads)
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.ui_download_quality),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                    Text(uiText(m.downloadQuality.detail),color=Muted,fontSize=12.sp)
                }
                Text(m.downloadQuality.label,color=Accent,fontSize=13.sp)
            }
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_download_liked_songs),stringResource(R.string.ui_keep_a_copy_of_every_song_you_like),m.autoDownloadLiked,m::setAutoDownloadLiked)
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_smart_downloads),stringResource(R.string.ui_save_the_songs_you_replay_most),m.smartDownloadsEnabled,m::setSmartDownloadsEnabled)
            SettingsDivider()
            SettingsToggle(stringResource(R.string.ui_wi_fi_only),stringResource(R.string.ui_avoid_mobile_data_for_downloads),m.downloadWifiOnly,m::setDownloadWifiOnly)
        }
        }
        SettingsCategory.MCP ->
            `in`.nishantapps.vesper.integration.mcp.McpSettings(m.mcp)
        SettingsCategory.DISCORD -> {
            val discordStatus by `in`.nishantapps.vesper.integration.discord.DiscordNative.status.collectAsState()
            val online=rememberValidatedInternet()
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                IntegrationProviderRow(R.drawable.ic_integration_discord, androidx.compose.ui.graphics.Color(0xff5865f2),
                    stringResource(R.string.ui_discord_presence_title), stringResource(R.string.ui_discord_presence_subtitle),
                    stringResource(if(!online) R.string.ui_discord_offline else if(discordStatus==3) R.string.ui_connected else R.string.ui_not_connected),
                    online && discordStatus==3) { onCategory(SettingsCategory.DISCORD_DETAILS) }
                IntegrationProviderRow(R.drawable.ic_integration_lastdotfm, androidx.compose.ui.graphics.Color(0xffd51007),
                    stringResource(R.string.ui_integration_lastfm), stringResource(R.string.ui_integration_lastfm_description),
                    stringResource(R.string.ui_integration_setup_required), false) { onCategory(SettingsCategory.LASTFM_DETAILS) }
            }
        }
        SettingsCategory.LASTFM_DETAILS -> {
            IntegrationProviderRow(R.drawable.ic_integration_lastdotfm, androidx.compose.ui.graphics.Color(0xffd51007),
                stringResource(R.string.ui_integration_lastfm), stringResource(R.string.ui_integration_lastfm_description),
                stringResource(R.string.ui_integration_setup_required), false, onClick=null)
            Text(stringResource(R.string.ui_integration_lastfm_unavailable),Modifier.padding(horizontal=4.dp),
                color=Muted,fontSize=14.sp,lineHeight=20.sp)
        }
        SettingsCategory.DISCORD_DETAILS -> {
            val context = LocalContext.current
            val online=rememberValidatedInternet()
            val prefs = remember(context) {
                `in`.nishantapps.vesper.integration.discord.DiscordPresencePreferences.get(context)
            }
            val key = `in`.nishantapps.vesper.integration.discord.DiscordPresencePreferences.KEY
            val discord = `in`.nishantapps.vesper.integration.discord.DiscordNative
            val status by discord.status.collectAsState()
            val delivery by discord.delivery.collectAsState()
            val username by discord.username.collectAsState()
            val avatarUrl by discord.avatar.collectAsState()
            val avatar by produceState<ImageBitmap?>(null,avatarUrl,online,status) {
                value=null
                if(online && status==3 && avatarUrl!=null) value=withContext(Dispatchers.IO) { loadDiscordAvatar(avatarUrl)?.asImageBitmap() }
            }
            val saved by discord.saved.collectAsState()
            var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean(key, false)) }
            var showArtist by remember(prefs) { mutableStateOf(prefs.getBoolean(DiscordPresencePreferences.ARTIST,true)) }
            var showProgress by remember(prefs) { mutableStateOf(prefs.getBoolean(DiscordPresencePreferences.PROGRESS,true)) }
            var showArtwork by remember(prefs) { mutableStateOf(prefs.getBoolean(DiscordPresencePreferences.ARTWORK,false)) }
            DisposableEffect(prefs) {
                val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,name ->
                    if(name==key || name==null) enabled=prefs.getBoolean(key,false)
                    if(name==DiscordPresencePreferences.ARTIST || name==null) showArtist=prefs.getBoolean(DiscordPresencePreferences.ARTIST,true)
                    if(name==DiscordPresencePreferences.PROGRESS || name==null) showProgress=prefs.getBoolean(DiscordPresencePreferences.PROGRESS,true)
                    if(name==DiscordPresencePreferences.ARTWORK || name==null) showArtwork=prefs.getBoolean(DiscordPresencePreferences.ARTWORK,false)
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            val connectionLabel = stringResource(if(!online) R.string.ui_discord_offline else when (status) {
                1 -> R.string.ui_discord_authorizing
                2 -> R.string.ui_discord_connecting
                3 -> R.string.ui_discord_connected
                4 -> R.string.ui_discord_connection_failed
                else -> R.string.ui_discord_disconnected
            })
            IntegrationProviderRow(R.drawable.ic_integration_discord, androidx.compose.ui.graphics.Color(0xff5865f2),
                stringResource(R.string.ui_discord_presence_title), stringResource(R.string.ui_discord_presence_subtitle),
                if(online && status==3 && username.isNotBlank()) "@$username" else connectionLabel, online && status==3, avatar=avatar.takeIf { online && status==3 }, onClick=null)
            if(online) SettingsGroup(stringResource(R.string.ui_discord_presence_preview)) {
                DiscordPresencePreview(m,showArtist,showProgress,showArtwork)
            } else Text(stringResource(R.string.ui_discord_offline_description),Modifier.padding(horizontal=4.dp),
                color=Muted,fontSize=14.sp,lineHeight=20.sp)
            if(online || status in 1..3 || enabled || saved) SettingsGroup(stringResource(R.string.ui_connected_services)) {
                /* Connection actions intentionally require a tap; the preview never shares activity. */
                if (online && (status == 0 || status == 4)) {
                    SettingsLink(stringResource(R.string.ui_discord_connect), stringResource(R.string.ui_discord_presence_requirement)) {
                        prefs.edit().putBoolean(key, false).apply()
                        enabled = false
                        discord.connect()
                    }
                }
                if(status in 1..3 || enabled || saved) {
                    SettingsLink(stringResource(R.string.ui_discord_disconnect), stringResource(R.string.ui_discord_disconnect_description)) {
                        prefs.edit().putBoolean(key, false).apply()
                        enabled = false
                        discord.disconnect()
                    }
                }
                if ((status == 3 && online) || enabled) {
                    SettingsToggle(stringResource(R.string.ui_discord_presence_enable),
                        stringResource(R.string.ui_discord_presence_privacy), enabled) { value ->
                        prefs.edit().putBoolean(key, value).apply()
                        enabled = value
                    }
                    if (online && enabled && delivery != 0) Text(
                        stringResource(if (delivery > 0) R.string.ui_discord_presence_sent else R.string.ui_discord_presence_failed),
                        Modifier.padding(15.dp), color=Muted, fontSize=12.sp)
                }
            }
            if(online) SettingsGroup(stringResource(R.string.ui_discord_customize)) {
                SettingsToggle(stringResource(R.string.ui_discord_show_artist),stringResource(R.string.ui_discord_show_artist_description),showArtist) {
                    showArtist=it; prefs.edit().putBoolean(DiscordPresencePreferences.ARTIST,it).apply()
                }
                SettingsDivider()
                SettingsToggle(stringResource(R.string.ui_discord_show_progress),stringResource(R.string.ui_discord_show_progress_description),showProgress) {
                    showProgress=it; prefs.edit().putBoolean(DiscordPresencePreferences.PROGRESS,it).apply()
                }
                SettingsDivider()
                SettingsToggle(stringResource(R.string.ui_discord_show_artwork),stringResource(R.string.ui_discord_show_artwork_description),showArtwork) {
                    showArtwork=it; prefs.edit().putBoolean(DiscordPresencePreferences.ARTWORK,it).apply()
                }
            }
        }
        SettingsCategory.EXTENSIONS -> if (FeatureFlags.EXTENSIONS) SettingsGroup(stringResource(R.string.ui_native_ui_extensions)) {
            SettingsLink(stringResource(R.string.ui_manage_extensions),stringResource(R.string.ui_install_and_arrange_native_ui_extensions),extensions)
        }
        SettingsCategory.LIBRARY -> {
        SettingsGroup(stringResource(R.string.ui_device_music)) {
            `in`.nishantapps.vesper.ui.library.DeviceMusicControls(m)
        }
        SettingsGroup(stringResource(R.string.ui_listening_insights)) {
            SettingsLink(stringResource(R.string.ui_vesper_insights),stringResource(R.string.ui_listening_time_top_songs_artists_and_albums),openInsights)
        }
        SettingsGroup(stringResource(R.string.ui_library)) {
            Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(stringResource(R.string.ui_saved_records),color=Ink);Text(m.liked.size.toString(),color=Muted)
            }
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(stringResource(R.string.ui_music_on_device),color=Ink);Text(m.deviceRecords.sumOf { it.tracks.size }.toString(),color=Muted)
            }
        }
        }
        SettingsCategory.ABOUT -> {
            val uri=LocalUriHandler.current
            val repo="https://github.com/vespermusicapp/vesper"
            fun openProjectLink(path:String="") {
                runCatching{uri.openUri(repo+path)}.onFailure{m.message=appText(R.string.ui_couldn_t_open_link)}
            }
            Column(Modifier.fillMaxWidth().padding(vertical=12.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Image(painterResource(R.drawable.ic_vesper),stringResource(R.string.app_name),Modifier.size(92.dp))
                Text(stringResource(R.string.app_name),color=Ink,fontSize=32.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-.8).sp)
                Text(stringResource(R.string.ui_music_in_your_hands),color=Muted,fontSize=15.sp)
                Text(stringResource(R.string.ui_version)+" "+BuildConfig.VERSION_NAME+(if(BuildConfig.DEBUG)stringResource(R.string.ui_debug) else ""),
                    color=Muted,fontSize=12.sp)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.ui_an_open_source_android_music_player_with_customizable_liquid_g),
                    Modifier.fillMaxWidth().padding(horizontal=12.dp),color=Muted,fontSize=14.sp,
                    lineHeight=21.sp,textAlign=TextAlign.Center)
            }
            SettingsGroup(stringResource(R.string.ui_project)) {
                SettingsLink(stringResource(R.string.ui_send_feedback),stringResource(R.string.ui_share_your_experience),feedback)
                SettingsDivider()
                SettingsLink(stringResource(R.string.ui_source_code),stringResource(R.string.ui_explore_vesper_on_github)){openProjectLink()}
                SettingsDivider()
                SettingsLink(stringResource(R.string.ui_report_a_bug_or_suggest_a_feature),stringResource(R.string.ui_help_improve_vesper)){openProjectLink("/issues")}
                SettingsDivider()
                SettingsLink(stringResource(R.string.ui_privacy_policy),stringResource(R.string.ui_how_vesper_handles_your_data)){openProjectLink("/blob/main/PRIVACY.md")}
                SettingsDivider()
                SettingsLink(stringResource(R.string.ui_license),stringResource(R.string.ui_gnu_general_public_license_v3_0_only)){openProjectLink("/blob/main/LICENSE")}
                SettingsDivider()
                SettingsLink(stringResource(R.string.ui_acknowledgements),stringResource(R.string.ui_open_source_libraries_and_contributors)){openProjectLink("/blob/main/ACKNOWLEDGEMENTS.md")}
            }
            SettingsGroup(stringResource(R.string.ui_updates)) {
                SettingsLink(stringResource(R.string.ui_check_for_updates),stringResource(R.string.ui_find_the_latest_stable_vesper_release),checkUpdates)
                SettingsDivider()
                SettingsLink(stringResource(R.string.ui_changelog),if(BuildConfig.DEBUG)stringResource(R.string.ui_preview_the_previous_release) else stringResource(R.string.ui_see_what_is_new_in_vesper),changelog)
                SettingsDivider()
                SettingsLink(stringResource(R.string.ui_replay_introduction),stringResource(R.string.ui_see_the_vesper_spotlight_tour_again),replayTour)
            }
        }
            }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        if(useSettingsPanels(maxWidth.value)) {
            val selected=currentCategory ?: SettingsCategory.ACCOUNT
            val sidebarWidth=settingsSidebarWidth(maxWidth.value).dp
            val density=LocalDensity.current
            val keyboardBottom=WindowInsets.ime.getBottom(density)
            val systemBottom=WindowInsets.systemBars.union(WindowInsets.displayCutout).getBottom(density)
            val scrollBottom=with(density){settingsScrollBottom(bottomClearance.value,
                keyboardBottom.toDp().value,systemBottom.toDp().value).dp}
            // Match the horizontal floating margin at the top, without
            // reserving the keyboard or bottom navigation in the panel bounds.
            val panelTop=WindowInsets.systemBars.union(WindowInsets.displayCutout)
                .asPaddingValues().calculateTopPadding()+16.dp
            Row(Modifier.fillMaxSize().padding(horizontal=16.dp).padding(top=panelTop),
                horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Column(Modifier.width(sidebarWidth).fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp)).background(Night.copy(alpha=.40f))
                    .padding(horizontal=12.dp).padding(top=(topClearance-panelTop+8.dp).coerceAtLeast(16.dp)),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    SettingsDirectory(query,{query=it},onCategory={onCategory(it)},compact=true,
                        selected=if(selected.isIntegrationPage()) { if(query.isBlank()) SettingsCategory.ACCOUNT else SettingsCategory.DISCORD } else selected,
                        listScroll=scrolls.getValue(null),listBottom=scrollBottom)
                }
                Column(Modifier.weight(1f).fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp)).background(Night.copy(alpha=.20f))
                    .padding(horizontal=20.dp).padding(top=(topClearance-panelTop+8.dp).coerceAtLeast(16.dp))) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (selected.isIntegrationPage()) {
                            IconButton(onClick={onCategory(parentSettingsCategory(selected))}) {
                                Icon(SettingsIcons.Back,stringResource(if(selected==SettingsCategory.DISCORD) R.string.ui_back_to_account else R.string.ui_back_to_integrations),Modifier.size(24.dp),tint=Ink)
                            }
                        }
                        Text(uiText(selected.title), Modifier.weight(1f), color=Ink,fontSize=28.sp,
                            fontWeight=FontWeight.SemiBold,letterSpacing=(-.6).sp,lineHeight=34.sp)
                        if (selected == SettingsCategory.MCP && m.mcp.active)
                            `in`.nishantapps.vesper.integration.mcp.McpDisconnectAction(m.mcp)
                    }
                    Spacer(Modifier.height(12.dp))
                    AnimatedContent(targetState=selected,modifier=Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                        transitionSpec={fadeIn(tween(200)) togetherWith fadeOut(tween(160,delayMillis=40))},
                        label="settings detail") { category ->
                        val current=category==selected
                        holder.SaveableStateProvider(category.name) {
                            Column(Modifier.fillMaxSize().then(if(current)Modifier else Modifier
                                .clearAndSetSemantics{}.pointerInput(category){
                                    awaitPointerEventScope {
                                        while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}
                                    }
                                }).verticalScroll(scrolls.getValue(category)).padding(bottom=scrollBottom),
                                verticalArrangement=Arrangement.spacedBy(20.dp)) { detail(category) }
                        }
                    }
                }
            }
        } else {
    val direction=if(LocalLayoutDirection.current==LayoutDirection.Ltr)1 else -1
    AnimatedContent(targetState=currentCategory,modifier=Modifier.fillMaxSize().imePadding().clipToBounds(),
        transitionSpec={
            val forward=targetState!=null && parentSettingsCategory(initialState)!=targetState
            val sign=if(forward)direction else -direction
            val enterFraction=if(forward).10f else .06f
            val exitFraction=if(forward).06f else .10f
            ((slideInHorizontally(tween(280,easing=FastOutSlowInEasing)){(it*sign*enterFraction).toInt()}+
                fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(240,easing=FastOutSlowInEasing)){(-it*sign*exitFraction).toInt()}+
                    fadeOut(tween(160,delayMillis=60)))).using(SizeTransform(clip=true))
        },label="settings page") { category ->
        val current=category==currentCategory
        holder.SaveableStateProvider(category?.name ?: "directory") {
        Column(Modifier.fillMaxSize().then(if(current)Modifier else Modifier
            .clearAndSetSemantics{}
            .pointerInput(category) {
                awaitPointerEventScope {
                    while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}
                }
            }).verticalScroll(scrolls.getValue(category)).padding(horizontal=20.dp)
        .padding(top=topClearance+8.dp,bottom=bottomClearance+24.dp),
        verticalArrangement=Arrangement.spacedBy(20.dp)) {
        if(category==null) {
            SettingsDirectory(query,{query=it},onCategory={if(current)onCategory(it)})
        } else {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                IconButton(onClick={if(current)onCategory(parentSettingsCategory(category))},enabled=current) {
                    Icon(SettingsIcons.Back,stringResource(when { category==SettingsCategory.DISCORD -> R.string.ui_back_to_account; category.isIntegrationPage() -> R.string.ui_back_to_integrations; else -> R.string.ui_back_to_settings }),Modifier.size(24.dp),tint=Ink)
                }
                Text(uiText(category.title),Modifier.weight(1f),color=Ink,fontSize=30.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-.8).sp,lineHeight=34.sp)
                if (category == SettingsCategory.MCP && current && m.mcp.active)
                    `in`.nishantapps.vesper.integration.mcp.McpDisconnectAction(m.mcp)
            }
            detail(category)
        }
        }
        }
    }
        }
    }
}

private fun SettingsCategory.icon():ImageVector=when(this) {
    SettingsCategory.ACCOUNT->SettingsIcons.Account
    SettingsCategory.APPEARANCE->SettingsIcons.Appearance
    SettingsCategory.PLAYBACK->SettingsIcons.Playback
    SettingsCategory.STORAGE->SettingsIcons.Storage
    SettingsCategory.CUSTOMIZATION->SettingsIcons.Customization
    SettingsCategory.EXTENSIONS->SettingsIcons.Extensions
    SettingsCategory.MCP,SettingsCategory.DISCORD,SettingsCategory.DISCORD_DETAILS,SettingsCategory.LASTFM_DETAILS->SettingsIcons.Integrations
    SettingsCategory.LIBRARY->SettingsIcons.Library
    SettingsCategory.ABOUT->SettingsIcons.About
}

private fun SettingsCategory.section():Int=when(this) {
    SettingsCategory.ACCOUNT,SettingsCategory.APPEARANCE,SettingsCategory.PLAYBACK,SettingsCategory.STORAGE->0
    SettingsCategory.CUSTOMIZATION,SettingsCategory.EXTENSIONS,SettingsCategory.MCP,SettingsCategory.DISCORD,SettingsCategory.DISCORD_DETAILS,SettingsCategory.LASTFM_DETAILS->1
    SettingsCategory.LIBRARY,SettingsCategory.ABOUT->2
}

@Composable
private fun ColumnScope.SettingsDirectory(query:String,onQuery:(String)->Unit,onCategory:(SettingsCategory)->Unit,
    compact:Boolean=false,selected:SettingsCategory?=null,listScroll:ScrollState?=null,listBottom:Dp=0.dp) {
    val focus=LocalFocusManager.current
    Text(stringResource(R.string.ui_settings),color=Ink,fontSize=if(compact)24.sp else 36.sp,fontWeight=FontWeight.SemiBold,
        letterSpacing=if(compact)(-.6).sp else (-1.4).sp,lineHeight=if(compact)30.sp else 42.sp)
    SettingsSearchField(query,{onQuery(it.take(120))})
    val localizedLabels=SettingsCategory.entries.associateWith { entry ->
        uiText(entry.title)+" "+uiText(entry.subtitle)
    }.toMutableMap()
    localizedLabels[SettingsCategory.APPEARANCE]=localizedLabels.getValue(SettingsCategory.APPEARANCE)+" "+stringResource(R.string.ui_app_language)+" "+stringResource(R.string.ui_language)+" "+stringResource(R.string.ui_app_font)
    val categories=matchingSettingsCategories(query,localizedLabels)
    Column(Modifier.fillMaxWidth().then(if(compact && listScroll!=null)
        Modifier.weight(1f).verticalScroll(listScroll).selectableGroup().padding(bottom=listBottom) else Modifier)) {
        categories.forEachIndexed { index,entry ->
            if(index>0) {
                if(query.isBlank() && categories[index-1].section()!=entry.section()) {
                    Spacer(Modifier.height(if(compact)8.dp else 12.dp))
                } else if(!compact) {
                    HorizontalDivider(Modifier.padding(start=56.dp,end=8.dp),color=Ink.copy(alpha=.055f))
                }
            }
            SettingsCategoryRow(entry,compact=compact,selected=entry==selected) {
                focus.clearFocus()
                onCategory(entry)
            }
        }
        if(categories.isEmpty())Text(stringResource(R.string.ui_no_matching_settings),Modifier.padding(vertical=24.dp),
            color=Muted,fontSize=14.sp)
        if(compact)Text(stringResource(R.string.ui_vesper_004aed986)+BuildConfig.VERSION_NAME,Modifier.padding(start=4.dp,top=14.dp),color=Muted,fontSize=12.sp)
    }
    if(!compact)Text(stringResource(R.string.ui_vesper_004aed986)+BuildConfig.VERSION_NAME,Modifier.padding(start=4.dp),color=Muted,fontSize=12.sp)
}

/** Fixed geometry in both empty and populated states. Only the clear glyph
 * changes; neither icon nor a custom font can remeasure the container. */
@Composable
private fun SettingsSearchField(query:String,onQuery:(String)->Unit) {
    val style=TextStyle(fontFamily=LocalAppFont.current,color=Ink,fontSize=14.sp,lineHeight=20.sp,
        platformStyle=PlatformTextStyle(includeFontPadding=false))
    BasicTextField(query,onQuery,Modifier.fillMaxWidth().height(48.dp).glass(18,.85f),
        singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),
        textStyle=style,cursorBrush=SolidColor(Accent),
        decorationBox={field->
            Row(Modifier.fillMaxSize().padding(start=10.dp,end=2.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                Icon(SettingsIcons.Search,null,Modifier.size(20.dp),tint=Muted)
                Box(Modifier.weight(1f).clipToBounds(),contentAlignment=Alignment.CenterStart) {
                    if(query.isEmpty())Text(stringResource(R.string.ui_search_settings),style=style.copy(color=Muted),
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    field()
                }
                Box(Modifier.width(40.dp).fillMaxHeight(),contentAlignment=Alignment.Center) {
                    if(query.isNotEmpty())IconButton(onClick={onQuery("")},modifier=Modifier.size(40.dp)) {
                        Icon(SettingsIcons.Close,stringResource(R.string.ui_clear_settings_search),Modifier.size(20.dp),tint=Muted)
                    }
                }
            }
        })
}

@Composable
private fun SettingsCategoryRow(entry:SettingsCategory,compact:Boolean=false,selected:Boolean=false,onClick:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,
        spring(dampingRatio=.85f,stiffness=450f),label="settings row press")
    Row(Modifier.fillMaxWidth().heightIn(min=if(compact)48.dp else 68.dp)
        .adaptiveFocusOutline(14).clip(RoundedCornerShape(14.dp))
        .background(if(selected)Accent.copy(alpha=.13f) else Ink.copy(alpha=.055f*amount))
        .then(if(compact)Modifier.selectable(selected=selected,interactionSource=interaction,indication=null,
            role=Role.Tab,onClick=onClick)
            else Modifier.clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=onClick))
        .padding(horizontal=if(compact)8.dp else 4.dp,vertical=if(compact)8.dp else 10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(compact)8.dp else 14.dp)) {
        Box(Modifier.size(if(compact)28.dp else 42.dp).graphicsLayer{
            scaleX=1f-.06f*amount;scaleY=1f-.06f*amount
        },contentAlignment=Alignment.Center) {
            Icon(entry.icon(),null,Modifier.size(if(compact)21.dp else 25.dp),tint=if(selected)Accent else Ink)
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(uiText(entry.title),color=if(selected)Accent else Ink,fontSize=if(compact)14.sp else 17.sp,
                fontWeight=FontWeight.SemiBold,lineHeight=if(compact)18.sp else 21.sp,
                maxLines=if(compact)2 else Int.MAX_VALUE,overflow=TextOverflow.Ellipsis)
            if(!compact)Text(uiText(entry.subtitle),color=Muted.copy(alpha=.92f),fontSize=12.sp,lineHeight=17.sp)
        }
        if(!compact)Icon(SettingsIcons.Chevron,null,Modifier.size(18.dp),tint=Muted.copy(alpha=.7f))
        else if(selected)Icon(SettingsIcons.Chevron,null,Modifier.size(15.dp),tint=Accent)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun AudioCacheSettings() {
    val context=LocalContext.current.applicationContext
    val cache=remember(context){SharedAudioCache.of(context)}
    var stats by remember{mutableStateOf<AudioCacheStats?>(null)}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    LaunchedEffect(cache) {
        while(true){stats=withContext(Dispatchers.IO){cache.stats()};delay(1500)}
    }
    SettingsGroup(stringResource(R.string.ui_streaming_cache)) {
        val current=stats
        Text(stringResource(R.string.ui_experimental_cache_for_eligible_streams_off_by_default_downloa),
            Modifier.padding(horizontal=12.dp),color=Muted,fontSize=13.sp,lineHeight=18.sp)
        if(current==null)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
        else {
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text(formatBytes(current.bytes)+stringResource(R.string.ui_cached),color=Ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                Text(if(current.limitMb==0)stringResource(R.string.ui_off) else stringResource(R.string.ui_value_mb , (current.limitMb).toString()),color=Muted,fontSize=12.sp)
            }
            if(current.limitMb>0) {
                Text(formatBytes(current.hitBytes)+stringResource(R.string.ui_read_from_cache)+formatBytes(current.upstreamBytes)+stringResource(R.string.ui_from_source),
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
                if(current.fallbackCount>0)Text(stringResource(R.string.ui_cache_fallback)+current.fallbackCount,
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
                if(!current.available)Text(stringResource(R.string.ui_cache_storage_unavailable_playback_uses_the_source),
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
            }
            if(current.limitMb>0)LinearProgressIndicator(progress={(current.bytes/(current.limitMb*1048576f)).coerceIn(0f,1f)},
                modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp),color=Accent)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                AUDIO_CACHE_LIMITS.forEach{limit->
                    GlassChoiceChip(selected=current.limitMb==limit,
                        onClick={if(!busy){busy=true;scope.launch{try{stats=withContext(Dispatchers.IO){cache.setLimit(limit);cache.stats()}}finally{busy=false}}}},
                        label={Text(if(limit==0)stringResource(R.string.ui_off) else if(limit==1024)stringResource(R.string.ui_1_gb) else stringResource(R.string.ui_value_mb , (limit).toString()),fontSize=11.sp)})
                }
            }
            SettingsLink(stringResource(R.string.ui_clear_streaming_cache),if(current.clearing)stringResource(R.string.ui_finishes_when_active_readers_close) else stringResource(R.string.ui_remove_temporary_audio_keep_downloads)) {
                if(!busy){busy=true;scope.launch{try{stats=withContext(Dispatchers.IO){cache.clear();cache.stats()}}finally{busy=false}}}
            }
        }
    }
}

@Composable
private fun IntegrationProviderRow(logo:Int,brand:androidx.compose.ui.graphics.Color,title:String,description:String,status:String,connected:Boolean,avatar:ImageBitmap?=null,onClick:(()->Unit)?) {
    val shape=RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Ink.copy(alpha=.045f))
        .then(if(onClick!=null) Modifier.adaptiveFocusOutline(18).clickable(role=Role.Button,onClick=onClick) else Modifier)
        .padding(14.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(brand),contentAlignment=Alignment.Center) {
            androidx.compose.foundation.Image(painterResource(logo),null,Modifier.size(27.dp))
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,color=Ink,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
            Text(description,color=Muted,fontSize=12.sp,lineHeight=16.sp)
            Text(status,color=if(connected) Accent else Muted,fontSize=12.sp,fontWeight=FontWeight.Medium)
        }
        if(avatar!=null) Image(avatar,null,Modifier.size(36.dp).clip(CircleShape),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
        if(onClick!=null) Icon(SettingsIcons.Chevron,null,Modifier.size(18.dp),tint=Muted)
    }
}

@Composable
private fun rememberValidatedInternet():Boolean {
    val context=LocalContext.current.applicationContext
    val connectivity=remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    fun isOnline():Boolean=runCatching {
        val caps=connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
    var online by remember(connectivity) { mutableStateOf(isOnline()) }
    DisposableEffect(connectivity) {
        val handler=Handler(Looper.getMainLooper())
        val refresh=Runnable { online=isOnline() }
        val callback=object:ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network:Network) { handler.post(refresh) }
            override fun onLost(network:Network) { handler.post(refresh) }
            override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities) { handler.post(refresh) }
        }
        val registered=runCatching { connectivity?.registerDefaultNetworkCallback(callback) }.isSuccess
        online=isOnline()
        onDispose {
            if(registered) runCatching { connectivity?.unregisterNetworkCallback(callback) }
            handler.removeCallbacks(refresh)
        }
    }
    return online
}

@Composable
private fun DiscordPresencePreview(m:RoomModel,showArtist:Boolean,showProgress:Boolean,showArtwork:Boolean) {
    val record=m.currentRecord
    val track=if(m.playing) record?.tracks?.getOrNull(m.trackIndex) else null
    val title=track?.title ?: stringResource(R.string.ui_integration_example_track)
    val artist=track?.artist?.takeIf { it.isNotBlank() } ?: if(track!=null) record?.artist.orEmpty() else stringResource(R.string.ui_integration_example_artist)
    val duration=if(track==null) 183_000L else m.duration.takeIf { it>0 } ?: (track.seconds*1000L).coerceAtLeast(0L)
    val elapsed=if(track==null) 47_000L else m.position.coerceIn(0L,duration)
    val progress=if(duration>0) (elapsed.toDouble()/duration).toFloat().coerceIn(0f,1f) else 0f
    val art=if(showArtwork && track!=null && record!=null) publicDiscordArtwork(track.id,track.artUri ?: track.queueOrigin(record).artUri) else null
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Ink.copy(alpha=.055f)).border(1.dp,Ink.copy(alpha=.08f),RoundedCornerShape(20.dp)).padding(15.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.ui_discord_listening_to_vesper),Modifier.weight(1f),color=Ink,fontSize=13.sp,fontWeight=FontWeight.Medium)
                Icon(painterResource(R.drawable.ic_integration_discord),null,Modifier.size(18.dp),tint=androidx.compose.ui.graphics.Color(0xff5865f2))
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(Ink.copy(alpha=.045f)),contentAlignment=Alignment.Center) {
                    if(art!=null && record!=null) Cover(record.copy(art=0,artUri=art),Modifier.fillMaxSize(),decodeSize=54.dp)
                    else Image(painterResource(R.drawable.ic_vesper),null,Modifier.size(48.dp))
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(title,color=Ink,fontSize=15.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(showArtist && artist.isNotBlank()) Text(artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(showProgress && duration>0) {
                        Row(Modifier.fillMaxWidth().padding(top=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            Text(`in`.nishantapps.vesper.playback.time(elapsed),color=Muted,fontSize=11.sp)
                            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(50)).background(Ink.copy(alpha=.13f))
                                .semantics { progressBarRangeInfo=ProgressBarRangeInfo(progress,0f..1f) }) {
                                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Accent))
                            }
                            Text(`in`.nishantapps.vesper.playback.time(duration),color=Muted,fontSize=11.sp)
                        }
                    }
                }
            }
        }
        Text(stringResource(if(track==null) R.string.ui_discord_preview_example else R.string.ui_discord_preview_current),Modifier.padding(horizontal=4.dp),color=Muted,fontSize=12.sp)
    }
}

@Composable
private fun SettingsGroup(title:String,content:@Composable ColumnScope.()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Text(uiText(title),Modifier.padding(start=4.dp),color=Ink,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
        Column(Modifier.fillMaxWidth(),content=content)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(horizontal=14.dp),color=Ink.copy(alpha=.08f))
}

@Composable
private fun SettingsLink(title:String,subtitle:String,onClick:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,
        spring(dampingRatio=.85f,stiffness=450f),label="settings option press")
    Row(Modifier.fillMaxWidth().adaptiveFocusOutline(16).clip(RoundedCornerShape(16.dp))
        .background(Ink.copy(alpha=.055f*amount))
        .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=onClick)
        .padding(horizontal=15.dp,vertical=14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(uiText(title),color=Ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            Text(uiText(subtitle),color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        Icon(SettingsIcons.Chevron,null,Modifier.size(18.dp),tint=Muted.copy(alpha=.7f))
    }
}

@Composable
private fun SettingsToggle(title:String,subtitle:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(uiText(title),color=Ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            Text(uiText(subtitle),color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange,modifier=Modifier.semantics { contentDescription=title })
    }
}
