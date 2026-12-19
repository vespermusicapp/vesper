package `in`.nishantapps.vesper.ui.settings

import java.util.Locale

/** A small searchable directory of existing settings, not a second settings store. */
internal enum class SettingsCategory(val title:String,val subtitle:String,val keywords:String) {
    ACCOUNT("Account","Connected services","youtube music sign in login manage account reconnect email"),
    APPEARANCE("Appearance","Player, lyrics and Liquid Glass","player settings layout mini-player background theme color motion reactive fluid auto-hide navigation language locale multilingual font typography google fonts app font size alignment blur highlight vinyl"),
    PLAYBACK("Playback","Audio quality, EQ and transitions","playback settings equalizer crossfade gapless speed tempo pitch stereo balance volume normalization loudness skip silence audio effects flac lossless bitrate sleep timer network adaptive buffering preload connection mobile data saver metered cellular wifi bandwidth recovery retry reconnect"),
    STORAGE("Storage & downloads","Offline music and download settings","streaming audio cache clear cache storage limit manage downloads quality wifi wi-fi only smart downloads download liked songs offline storage verify queue backup restore export import migration"),
    CUSTOMIZATION("Customization","Home shelves and player gestures","customize home reset layout compact cards artist names subtitles play buttons widgets swipe left swipe right swipe down swipe up double-tap artwork gestures"),
    EXTENSIONS("Extensions","Manage installed extensions","import file install extension enable disable native UI"),
    MCP("MCP","Connect a gateway or view another Vesper device","mcp connect gateway chatgpt pairing admin client code"),
    INTEGRATIONS("Android assistants","Android assistant access","android appfunctions ai playback access assistant gemini permissions"),
    LIBRARY("Library & insights","Saved music and listening statistics","saved records imported songs music on device listening time top songs artists albums vesper insights history automatic music scan index mediastore permissions device audio"),
    ABOUT("About","Updates, changelog and version","app information source code github open source license privacy acknowledgements report bug feature check for updates software update release notes changelog replay introduction spotlight tour version")
}

internal fun matchingSettingsCategories(query:String,localizedLabels:Map<SettingsCategory,String> = emptyMap()):List<SettingsCategory> {
    val words=query.trim().lowercase(Locale.ROOT).split(Regex("""\s+""")).filter{it.isNotEmpty()}
    return SettingsCategory.entries.filter{category->
        val searchable=(category.title+" "+category.subtitle+" "+category.keywords+" "+localizedLabels[category].orEmpty()).lowercase(Locale.ROOT)
        words.all{it in searchable}
    }
}

/** Use the actual available window width, not the physical device. */
internal fun useSettingsPanels(widthDp:Float):Boolean=widthDp>=700f
internal fun settingsSidebarWidth(widthDp:Float):Float=(widthDp*.26f).coerceIn(224f,280f)

/** Apply keyboard clearance inside the scrolling list, never to panel bounds. */
internal fun settingsScrollBottom(chromeDp:Float,imeDp:Float,systemBottomDp:Float):Float =
    maxOf(chromeDp+12f,(imeDp-systemBottomDp).coerceAtLeast(0f)+12f)
