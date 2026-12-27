package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

import java.util.Locale
import `in`.nishantapps.vesper.core.model.FeatureFlags

/** A small searchable directory of existing settings, not a second settings store. */
internal enum class SettingsCategory(val titleRes:Int,val subtitleRes:Int,val keywords:String) {
    ACCOUNT(R.string.ui_account,R.string.ui_connected_services,"youtube music sign in login manage account reconnect email integrations discord rich presence last.fm lastfm scrobbling"),
    YOUTUBE_ACCOUNT(R.string.ui_youtube_music_8f8af6c32,R.string.ui_connected_services,""),
    INTEGRATIONS(R.string.ui_integrations,R.string.ui_connected_services,""),
    DISCORD(R.string.ui_integration_discord,R.string.ui_discord_rich_presence,""),
    APPEARANCE(R.string.ui_appearance,R.string.ui_player_lyrics_and_liquid_glass,"player settings lyrics layout mini-player background theme color motion reactive fluid auto-hide navigation language locale multilingual font typography google fonts app font size alignment blur highlight vinyl"),
    APP_LANGUAGE(R.string.ui_app_language,R.string.ui_language,""),
    APP_FONT(R.string.ui_app_font,R.string.ui_typography,""),
    PLAYER_SETTINGS(R.string.ui_player_settings,R.string.ui_player_appearance_and_additional_controls,""),
    PLAYER_LAYOUT(R.string.ui_player_layout,R.string.ui_player_appearance_and_additional_controls,""),
    MINI_PLAYER_STYLE(R.string.ui_mini_player_style,R.string.ui_player_appearance_and_additional_controls,""),
    LYRICS_APPEARANCE(R.string.ui_lyrics_appearance,R.string.ui_font_size_alignment_blur_and_highlight,""),
    BACKGROUND(R.string.ui_background,R.string.ui_player_background,""),
    PLAYBACK(R.string.ui_playback,R.string.ui_audio_quality_eq_and_transitions,"playback settings equalizer crossfade gapless speed tempo pitch stereo balance volume normalization loudness skip silence audio effects flac lossless bitrate sleep timer network adaptive buffering preload connection mobile data saver metered cellular wifi bandwidth recovery retry reconnect"),
    EQUALIZER(R.string.ui_eq_room,R.string.ui_audio_quality_equalizer,""),
    STORAGE(R.string.ui_storage_downloads,R.string.ui_offline_music_and_download_settings,"streaming audio cache clear cache storage limit manage downloads quality wifi wi-fi only smart downloads download liked songs offline storage verify queue backup restore export import migration"),
    DOWNLOADS(R.string.ui_downloads,R.string.ui_offline_music_and_download_settings,""),
    CUSTOMIZATION(R.string.ui_customization,R.string.ui_home_shelves_and_player_gestures,"customize home reset layout compact cards artist names subtitles play buttons widgets swipe left swipe right swipe down swipe up double-tap artwork gestures haptic feedback slider vibration motor strength"),
    EXTENSIONS(R.string.ui_extensions,R.string.ui_manage_installed_extensions,"import file install extension enable disable native UI"),
    MANAGE_EXTENSIONS(R.string.ui_manage_extensions,R.string.ui_native_ui_extensions,""),
    MCP(R.string.ui_mcp,R.string.ui_connect_a_gateway_or_view_another_vesper_device,"mcp connect gateway chatgpt pairing admin client code"),
    LIBRARY(R.string.ui_library_insights,R.string.ui_saved_music_and_listening_statistics,"saved records imported songs music on device listening time top songs artists albums vesper insights history automatic music scan index mediastore permissions device audio"),
    INSIGHTS(R.string.ui_vesper_insights,R.string.ui_listening_time_top_songs_artists_and_albums,""),
    ABOUT(R.string.ui_about,R.string.ui_updates_changelog_and_version,"app information source code github open source license privacy acknowledgements report bug feature check for updates software update release notes changelog replay introduction spotlight tour version"),
    SOFTWARE_UPDATE(R.string.ui_software_update,R.string.ui_find_the_latest_stable_vesper_release,""),
    CHANGELOG(R.string.ui_changelog,R.string.ui_see_what_is_new_in_vesper,""),
    FEEDBACK(R.string.ui_send_feedback,R.string.ui_share_your_experience,"")
;
    val title:String get()=appText(titleRes)
    val subtitle:String get()=appText(subtitleRes)
}

internal fun matchingSettingsCategories(query:String,localizedLabels:Map<SettingsCategory,String> = emptyMap(),
    extensionsEnabled:Boolean = FeatureFlags.EXTENSIONS):List<SettingsCategory> {
    val words=query.trim().lowercase(Locale.ROOT).split(Regex("""\s+""")).filter{it.isNotEmpty()}
    return SettingsCategory.entries.filter{category->
        if (settingsParent(category)!=null) return@filter false
        if (!extensionsEnabled && category == SettingsCategory.EXTENSIONS) return@filter false
        val searchable=(category.keywords+" "+localizedLabels[category].orEmpty()).lowercase(Locale.ROOT)
        words.all{it in searchable}
    }
}

internal fun settingsParent(category:SettingsCategory?):SettingsCategory? = when(category) {
    SettingsCategory.EQUALIZER -> SettingsCategory.PLAYBACK
    SettingsCategory.INTEGRATIONS,SettingsCategory.YOUTUBE_ACCOUNT -> SettingsCategory.ACCOUNT
    SettingsCategory.APP_LANGUAGE,SettingsCategory.APP_FONT,SettingsCategory.PLAYER_SETTINGS,
    SettingsCategory.PLAYER_LAYOUT,SettingsCategory.MINI_PLAYER_STYLE,SettingsCategory.LYRICS_APPEARANCE,
    SettingsCategory.BACKGROUND -> SettingsCategory.APPEARANCE
    SettingsCategory.DOWNLOADS -> SettingsCategory.STORAGE
    SettingsCategory.INSIGHTS -> SettingsCategory.LIBRARY
    SettingsCategory.MANAGE_EXTENSIONS -> SettingsCategory.EXTENSIONS
    SettingsCategory.SOFTWARE_UPDATE,SettingsCategory.CHANGELOG,SettingsCategory.FEEDBACK -> SettingsCategory.ABOUT
    SettingsCategory.DISCORD -> SettingsCategory.INTEGRATIONS
    else -> null
}

internal fun settingsRoot(category:SettingsCategory):SettingsCategory =
    settingsParent(category)?.let(::settingsRoot) ?: category

/** Use the actual available window width, not the physical device. */
internal fun useSettingsPanels(widthDp:Float):Boolean=widthDp>=700f
internal fun settingsSidebarWidth(widthDp:Float):Float=(widthDp*.26f).coerceIn(224f,280f)

/** Apply keyboard clearance inside the scrolling list, never to panel bounds. */
internal fun settingsScrollBottom(chromeDp:Float,imeDp:Float,systemBottomDp:Float):Float =
    maxOf(chromeDp+12f,(imeDp-systemBottomDp).coerceAtLeast(0f)+12f)


/** These editors already own a scroll container (or a bounded LazyColumn). */
internal fun settingsPageOwnsScroll(category:SettingsCategory):Boolean = when(category) {
    SettingsCategory.APP_LANGUAGE,SettingsCategory.APP_FONT,SettingsCategory.PLAYER_LAYOUT,
    SettingsCategory.MINI_PLAYER_STYLE,SettingsCategory.LYRICS_APPEARANCE,SettingsCategory.BACKGROUND,
    SettingsCategory.DOWNLOADS,SettingsCategory.MANAGE_EXTENSIONS,SettingsCategory.INSIGHTS,
    SettingsCategory.SOFTWARE_UPDATE,SettingsCategory.CHANGELOG,SettingsCategory.FEEDBACK -> true
    else -> false
}

/** Contextual player commands also open the corresponding real settings page. */
internal fun settingsDestinationForRoute(route:String?):SettingsCategory? = when(route) {
    "Playback settings" -> SettingsCategory.PLAYBACK
    "Equalizer room" -> SettingsCategory.EQUALIZER
    "Player settings" -> SettingsCategory.PLAYER_SETTINGS
    "Player layout" -> SettingsCategory.PLAYER_LAYOUT
    "Mini-player style" -> SettingsCategory.MINI_PLAYER_STYLE
    "Lyrics appearance" -> SettingsCategory.LYRICS_APPEARANCE
    "App language" -> SettingsCategory.APP_LANGUAGE
    "App font" -> SettingsCategory.APP_FONT
    "Background" -> SettingsCategory.BACKGROUND
    else -> null
}
