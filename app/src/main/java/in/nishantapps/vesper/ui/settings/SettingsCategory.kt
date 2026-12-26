package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

import java.util.Locale
import `in`.nishantapps.vesper.core.model.FeatureFlags

/** A small searchable directory of existing settings, not a second settings store. */
internal enum class SettingsCategory(val titleRes:Int,val subtitleRes:Int,val keywords:String) {
    ACCOUNT(R.string.ui_account,R.string.ui_connected_services,"youtube music sign in login manage account reconnect email"),
    APPEARANCE(R.string.ui_appearance,R.string.ui_player_lyrics_and_liquid_glass,"player settings lyrics layout mini-player background theme color motion reactive fluid auto-hide navigation language locale multilingual font typography google fonts app font size alignment blur highlight vinyl"),
    PLAYBACK(R.string.ui_playback,R.string.ui_audio_quality_eq_and_transitions,"playback settings equalizer crossfade gapless speed tempo pitch stereo balance volume normalization loudness skip silence audio effects flac lossless bitrate sleep timer network adaptive buffering preload connection mobile data saver metered cellular wifi bandwidth recovery retry reconnect"),
    STORAGE(R.string.ui_storage_downloads,R.string.ui_offline_music_and_download_settings,"streaming audio cache clear cache storage limit manage downloads quality wifi wi-fi only smart downloads download liked songs offline storage verify queue backup restore export import migration"),
    CUSTOMIZATION(R.string.ui_customization,R.string.ui_home_shelves_and_player_gestures,"customize home reset layout compact cards artist names subtitles play buttons widgets swipe left swipe right swipe down swipe up double-tap artwork gestures"),
    EXTENSIONS(R.string.ui_extensions,R.string.ui_manage_installed_extensions,"import file install extension enable disable native UI"),
    MCP(R.string.ui_mcp,R.string.ui_connect_a_gateway_or_view_another_vesper_device,"mcp connect gateway chatgpt pairing admin client code"),
    // Keep the legacy enum ID for Android saved-state compatibility; this is the Account integrations subpage.
    DISCORD(R.string.ui_integrations,R.string.ui_account_integrations_subtitle,"integrations discord rich presence activity listening share last.fm lastfm scrobbling"),
    DISCORD_DETAILS(R.string.ui_discord_presence_title,R.string.ui_discord_presence_subtitle,""),
    LASTFM_DETAILS(R.string.ui_integration_lastfm,R.string.ui_integration_lastfm_description,""),
    LIBRARY(R.string.ui_library_insights,R.string.ui_saved_music_and_listening_statistics,"saved records imported songs music on device listening time top songs artists albums vesper insights history automatic music scan index mediastore permissions device audio"),
    ABOUT(R.string.ui_about,R.string.ui_updates_changelog_and_version,"app information source code github open source license privacy acknowledgements report bug feature check for updates software update release notes changelog replay introduction spotlight tour version")
;
    val title:String get()=appText(titleRes)
    val subtitle:String get()=appText(subtitleRes)
}

internal fun matchingSettingsCategories(query:String,localizedLabels:Map<SettingsCategory,String> = emptyMap(),
    extensionsEnabled:Boolean = FeatureFlags.EXTENSIONS, discordEnabled:Boolean = `in`.nishantapps.vesper.BuildConfig.DISCORD_PRESENCE_AVAILABLE):List<SettingsCategory> {
    val words=query.trim().lowercase(Locale.ROOT).split(Regex("""\s+""")).filter{it.isNotEmpty()}
    return SettingsCategory.entries.filter{category->
        if (!extensionsEnabled && category == SettingsCategory.EXTENSIONS) return@filter false
        // Nested integrations are reached from Account; direct search still works.
        if (category == SettingsCategory.DISCORD_DETAILS || category == SettingsCategory.LASTFM_DETAILS) return@filter false
        if (category == SettingsCategory.DISCORD && (!discordEnabled || words.isEmpty())) return@filter false
        val searchable=(category.keywords+" "+localizedLabels[category].orEmpty()).lowercase(Locale.ROOT)
        words.all{it in searchable}
    }
}

/** Integrations is an Account subpage; all other categories return to the directory. */
internal fun parentSettingsCategory(category:SettingsCategory?):SettingsCategory? =
    when(category) {
        SettingsCategory.DISCORD -> SettingsCategory.ACCOUNT
        SettingsCategory.DISCORD_DETAILS, SettingsCategory.LASTFM_DETAILS -> SettingsCategory.DISCORD
        else -> null
    }

internal fun SettingsCategory?.isIntegrationPage():Boolean =
    this == SettingsCategory.DISCORD || this == SettingsCategory.DISCORD_DETAILS || this == SettingsCategory.LASTFM_DETAILS

/** Use the actual available window width, not the physical device. */
internal fun useSettingsPanels(widthDp:Float):Boolean=widthDp>=700f
internal fun settingsSidebarWidth(widthDp:Float):Float=(widthDp*.26f).coerceIn(224f,280f)

/** Apply keyboard clearance inside the scrolling list, never to panel bounds. */
internal fun settingsScrollBottom(chromeDp:Float,imeDp:Float,systemBottomDp:Float):Float =
    maxOf(chromeDp+12f,(imeDp-systemBottomDp).coerceAtLeast(0f)+12f)
