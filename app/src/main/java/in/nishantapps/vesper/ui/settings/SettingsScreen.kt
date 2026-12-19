package `in`.nishantapps.vesper.ui.settings
import `in`.nishantapps.vesper.ui.localization.*


import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.R
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import `in`.nishantapps.vesper.integrations.AssistantAccess
import vesper.appfunctions.AppFunctionAvailability
import androidx.compose.ui.platform.LocalContext
import android.os.Build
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SettingsScreen(
    m:RoomModel, scrolls:Map<SettingsCategory?,ScrollState>, topClearance:Dp,bottomClearance:Dp,
    currentCategory:SettingsCategory?,onCategory:(SettingsCategory?)->Unit,
    account:()->Unit,customize:()->Unit,playback:()->Unit,resetHome:()->Unit,background:()->Unit,openInsights:()->Unit,playerAppearance:()->Unit,miniAppearance:()->Unit,lyricsAppearance:()->Unit,replayTour:()->Unit,checkUpdates:()->Unit,changelog:()->Unit,playerSettings:()->Unit,downloads:()->Unit,extensions:()->Unit,appFont:()->Unit,language:()->Unit
) {
    val options=m.homePreferences
    val holder=rememberSaveableStateHolder()
    var query by rememberSaveable { mutableStateOf("") }
    val detail:@Composable (SettingsCategory)->Unit = { category ->
            when(category) {
        SettingsCategory.ACCOUNT -> SettingsGroup("Connected services") {
            val info=m.youtubeAccountInfo
            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).glass(26),contentAlignment=Alignment.Center) {
                    ProviderIcon(Source.YOUTUBE,Modifier.size(27.dp))
                }
                Column(Modifier.weight(1f).padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(if(m.youtubeAccountConnected) info?.name ?: m.youtubeAccountName ?: "YouTube Music"
                        else "YouTube Music",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium,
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
                        m.youtubeAccountBusy -> "Checking account…"
                        m.youtubeAccountConnected -> "Connected"
                        m.youtubeAccountSaved -> "Saved account · reconnect if needed"
                        else -> "Not connected"
                    }),color=if(m.youtubeAccountConnected)Accent else Muted,fontSize=12.sp)
                }
            }
            SettingsDivider()
            SettingsLink(if(m.youtubeAccountSaved || m.youtubeAccountConnected)"Manage account" else "Sign in",
                "YouTube Music",account)
        }
        SettingsCategory.CUSTOMIZATION -> {
        SettingsGroup("Home") {
            SettingsLink("Customize Home","Reorder shelves, change layouts and manage widgets",customize)
            SettingsDivider()
            SettingsToggle("Compact cards","Fit more artwork on screen",options.compact) {
                m.updateHomePreferences(m.homePreferences.copy(compact=it))
            }
            SettingsDivider()
            SettingsToggle("Artist names and subtitles","Show secondary text on Home",options.showSubtitles) {
                m.updateHomePreferences(m.homePreferences.copy(showSubtitles=it))
            }
            SettingsDivider()
            SettingsToggle("Play buttons","Show quick playback controls on cards",options.showPlayButtons) {
                m.updateHomePreferences(m.homePreferences.copy(showPlayButtons=it))
            }
            SettingsDivider()
            SettingsLink("Reset Home layout","Restore the default shelf order and visibility",resetHome)
        }
        SettingsGroup("Player gestures") {
            PlayerGesture.entries.forEachIndexed { i,gesture ->
                if(i>0)SettingsDivider()
                SettingsToggle(gesture.label,gesture.detail,m.playerGestures.enabled(gesture)) {
                    m.updatePlayerGesture(gesture,it)
                }
            }
        }
        }
        SettingsCategory.APPEARANCE -> {
        SettingsGroup("Language") {
            val context=LocalContext.current
            val selected=AppLanguages.selected(context)
            SettingsLink("App language",selected.nativeName,language)
        }
        SettingsGroup("Typography") {
            val font by `in`.nishantapps.vesper.data.fonts.GoogleFontStore.active.collectAsState()
            SettingsLink("App font",font?.name ?: "System default",appFont)
        }
        SettingsGroup("Player & background") {
            SettingsLink("Player settings","Player appearance and additional controls",playerSettings)
            SettingsDivider()
            SettingsLink("Player layout",m.playerLayout.label,playerAppearance)
            SettingsDivider()
            SettingsLink("Mini-player style",m.miniPlayerStyle.label,miniAppearance)
            SettingsDivider()
            SettingsLink("Lyrics appearance","Font, size, alignment, blur and highlight",lyricsAppearance)
            SettingsDivider()
            SettingsLink("Background",m.backgroundPreferences.mode.label,background)
            SettingsDivider()
            SettingsToggle("Motion-reactive fluid","Respond to the movement of your phone",m.motionBackground,m::updateMotionBackground)
            SettingsDivider()
            SettingsToggle("Auto-hide navigation","Hide the navigation after 5 seconds of inactivity while playing",
                m.hideIdleNavigation,m::updateHideIdleNavigation)
        }
        }
        SettingsCategory.PLAYBACK -> {
        SettingsGroup("Audio") {
            SettingsLink("Playback settings","Quality, equalizer, stereo balance and playback controls",playback)
            SettingsDivider()
            val context=LocalContext.current.applicationContext
            val prefs=remember(context){bufferingPreferences(context)}
            var adaptive by remember{mutableStateOf(prefs.getBoolean(ADAPTIVE_BUFFERING_KEY,true))}
            SettingsToggle("Adaptive buffering","Adjust buffering and preload to connection quality",adaptive){value->
                adaptive=value
                prefs.edit().putBoolean(ADAPTIVE_BUFFERING_KEY,value).apply()
            }
            SettingsDivider()
            var recovery by remember{mutableStateOf(prefs.getBoolean(NETWORK_RECOVERY_KEY,true))}
            SettingsToggle("Automatic network recovery","Retry interrupted streams when the connection returns",recovery){value->
                recovery=value
                prefs.edit().putBoolean(NETWORK_RECOVERY_KEY,value).apply()
            }
        }
        SettingsGroup("Mobile data") {
            val context=LocalContext.current.applicationContext
            val prefs=remember(context){bufferingPreferences(context)}
            var saver by remember{mutableStateOf(prefs.getBoolean(DATA_SAVER_KEY,false))}
            var low by remember{mutableStateOf(prefs.getBoolean(DATA_SAVER_LOW_KEY,true))}
            SettingsToggle("Data Saver","On metered networks: defer new automatic downloads and lossless upgrades; turn off remote preloading",saver){value->
                saver=value
                prefs.edit().putBoolean(DATA_SAVER_KEY,value).apply()
                `in`.nishantapps.vesper.data.downloads.DownloadQueue.start(context)
            }
            if(saver) {
                SettingsDivider()
                SettingsToggle("Lower streaming quality","Use lower quality for newly prepared tracks; manual choices still apply",low){value->
                    low=value
                    prefs.edit().putBoolean(DATA_SAVER_LOW_KEY,value).apply()
                }
            }
        }
        }
        SettingsCategory.STORAGE -> {
        SettingsGroup("Backup & restore") {
            BackupSettingsPanel(m)
        }
        AudioCacheSettings()
        SettingsGroup("Downloads") {
            SettingsLink("Manage downloads",
                m.downloadedRecords.size.toString()+" saved · "+formatBytes(m.downloadStorage.total),downloads)
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(uiText("Download quality"),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                    Text(m.downloadQuality.detail,color=Muted,fontSize=12.sp)
                }
                Text(m.downloadQuality.label,color=Accent,fontSize=13.sp)
            }
            SettingsDivider()
            SettingsToggle("Download liked songs","Keep a copy of every song you like",m.autoDownloadLiked,m::setAutoDownloadLiked)
            SettingsDivider()
            SettingsToggle("Smart downloads","Save the songs you replay most",m.smartDownloadsEnabled,m::setSmartDownloadsEnabled)
            SettingsDivider()
            SettingsToggle("Wi-Fi only","Avoid mobile data for downloads",m.downloadWifiOnly,m::setDownloadWifiOnly)
        }
        }
        SettingsCategory.MCP ->
            `in`.nishantapps.vesper.integration.mcp.McpSettings(m.mcp)
        SettingsCategory.INTEGRATIONS -> {
            val context=LocalContext.current.applicationContext
            val available=remember(context) {
                Build.VERSION.SDK_INT>=36 && AppFunctionAvailability.supported(context)
            }
            if(available && Build.VERSION.SDK_INT>=36) {
                var enabled by remember { mutableStateOf(AssistantAccess.enabled(context)) }
                var syncing by remember { mutableStateOf(false) }
                var status by remember { mutableStateOf("") }
                // Revocation takes effect immediately at the service gate, even if
                // the OS metadata index is busy. Reconcile on every settings visit.
                LaunchedEffect(enabled) {
                    syncing=true
                    try {
                        status=if(AppFunctionAvailability.synchronize(context)) {
                            if(enabled)"Available to authorized Android assistants." else "AI access disabled."
                        } else "Android registration is not ready. Reopen Settings to retry."
                    } finally { syncing=false }
                }
                SettingsGroup("AI playback access") {
                    SettingsToggle("AI playback access",
                        "Allow supported Android assistants to control playback and read the current queue.",
                        enabled) { value ->
                            AssistantAccess.setEnabled(context,value)
                            enabled=value
                        }
                    Text(uiText(if(syncing)"Updating Android registration…" else status.ifBlank {
                        "Off by default. No account credentials or listening history are shared."
                    }),Modifier.padding(horizontal=15.dp,vertical=10.dp),color=Muted,fontSize=12.sp)
                }
            } else SettingsGroup("Android assistants") {
                Text("AI playback access requires an Android 16 or newer device with AppFunctions support.",
                    Modifier.padding(horizontal=15.dp,vertical=12.dp),color=Muted,fontSize=14.sp)
            }
        }
        SettingsCategory.EXTENSIONS -> SettingsGroup("Native UI extensions") {
            SettingsLink("Manage extensions","Install and arrange native UI extensions",extensions)
        }
        SettingsCategory.LIBRARY -> {
        SettingsGroup("Device music") {
            `in`.nishantapps.vesper.ui.library.DeviceMusicControls(m)
        }
        SettingsGroup("Listening insights") {
            SettingsLink("Vesper Insights","Listening time, top songs, artists and albums",openInsights)
        }
        SettingsGroup("Library") {
            Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(uiText("Saved records"),color=Ink);Text(m.liked.size.toString(),color=Muted)
            }
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(uiText("Music on device"),color=Ink);Text(m.deviceRecords.sumOf { it.tracks.size }.toString(),color=Muted)
            }
        }
        }
        SettingsCategory.ABOUT -> {
            val uri=LocalUriHandler.current
            val repo="https://github.com/vespermusicapp/vesper"
            fun openProjectLink(path:String="") {
                runCatching{uri.openUri(repo+path)}.onFailure{m.message="Couldn't open link."}
            }
            Column(Modifier.fillMaxWidth().padding(vertical=12.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Image(painterResource(R.drawable.ic_vesper),"Vesper",Modifier.size(92.dp))
                Text("Vesper",color=Ink,fontSize=32.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-.8).sp)
                Text("Music, in your hands.",color=Muted,fontSize=15.sp)
                Text(uiText("Version")+" "+BuildConfig.VERSION_NAME+(if(BuildConfig.DEBUG)" · Debug" else ""),
                    color=Muted,fontSize=12.sp)
                Spacer(Modifier.height(6.dp))
                Text("An open-source Android music player with customizable Liquid Glass, immersive lyrics and artwork-reactive backgrounds.",
                    Modifier.fillMaxWidth().padding(horizontal=12.dp),color=Muted,fontSize=14.sp,
                    lineHeight=21.sp,textAlign=TextAlign.Center)
            }
            SettingsGroup("Project") {
                SettingsLink("Source code","Explore Vesper on GitHub"){openProjectLink()}
                SettingsDivider()
                SettingsLink("Report a bug or suggest a feature","Help improve Vesper"){openProjectLink("/issues")}
                SettingsDivider()
                SettingsLink("Privacy policy","How Vesper handles your data"){openProjectLink("/blob/main/PRIVACY.md")}
                SettingsDivider()
                SettingsLink("License","GNU General Public License v3.0 only"){openProjectLink("/blob/main/LICENSE")}
                SettingsDivider()
                SettingsLink("Acknowledgements","Open-source libraries and contributors"){openProjectLink("/blob/main/ACKNOWLEDGEMENTS.md")}
            }
            SettingsGroup("Updates") {
                SettingsLink("Check for updates","Find the latest stable Vesper release",checkUpdates)
                SettingsDivider()
                SettingsLink("Changelog",if(BuildConfig.DEBUG)"Preview the previous release" else "See what is new in Vesper",changelog)
                SettingsDivider()
                SettingsLink("Replay introduction","See the Vesper spotlight tour again",replayTour)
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
                        selected=selected,listScroll=scrolls.getValue(null),listBottom=scrollBottom)
                }
                Column(Modifier.weight(1f).fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp)).background(Night.copy(alpha=.20f))
                    .padding(horizontal=20.dp).padding(top=(topClearance-panelTop+8.dp).coerceAtLeast(16.dp))) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(uiText(selected.title), Modifier.weight(1f), color=Ink,fontSize=28.sp,
                            fontWeight=FontWeight.SemiBold,letterSpacing=(-.6).sp,lineHeight=34.sp)
                        if (selected == SettingsCategory.MCP && m.mcp.active)
                            `in`.nishantapps.vesper.integration.mcp.McpDisconnectAction(m.mcp)
                    }
                    Spacer(Modifier.height(12.dp))
                    AnimatedContent(targetState=selected,modifier=Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                        transitionSpec={fadeIn(tween(180,delayMillis=50)) togetherWith fadeOut(tween(100))},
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
            val forward=targetState!=null
            val sign=if(forward)direction else -direction
            val enterFraction=if(forward).22f else .12f
            val exitFraction=if(forward).12f else .22f
            ((slideInHorizontally(tween(340,easing=FastOutSlowInEasing)){(it*sign*enterFraction).toInt()}+
                fadeIn(tween(240,delayMillis=30))) togetherWith
                (slideOutHorizontally(tween(300,easing=FastOutSlowInEasing)){(-it*sign*exitFraction).toInt()}+
                    fadeOut(tween(200)))).using(SizeTransform(clip=true))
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
                IconButton(onClick={if(current)onCategory(null)},enabled=current) {
                    Icon(SettingsIcons.Back,uiText("Back to Settings"),Modifier.size(24.dp),tint=Ink)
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
    SettingsCategory.MCP,SettingsCategory.INTEGRATIONS->SettingsIcons.Integrations
    SettingsCategory.LIBRARY->SettingsIcons.Library
    SettingsCategory.ABOUT->SettingsIcons.About
}

private fun SettingsCategory.section():Int=when(this) {
    SettingsCategory.ACCOUNT,SettingsCategory.APPEARANCE,SettingsCategory.PLAYBACK,SettingsCategory.STORAGE->0
    SettingsCategory.CUSTOMIZATION,SettingsCategory.EXTENSIONS,SettingsCategory.MCP,SettingsCategory.INTEGRATIONS->1
    SettingsCategory.LIBRARY,SettingsCategory.ABOUT->2
}

@Composable
private fun ColumnScope.SettingsDirectory(query:String,onQuery:(String)->Unit,onCategory:(SettingsCategory)->Unit,
    compact:Boolean=false,selected:SettingsCategory?=null,listScroll:ScrollState?=null,listBottom:Dp=0.dp) {
    val focus=LocalFocusManager.current
    Text(uiText("Settings"),color=Ink,fontSize=if(compact)24.sp else 36.sp,fontWeight=FontWeight.SemiBold,
        letterSpacing=if(compact)(-.6).sp else (-1.4).sp,lineHeight=if(compact)30.sp else 42.sp)
    SettingsSearchField(query,{onQuery(it.take(120))})
    val localizedLabels=SettingsCategory.entries.associateWith { entry ->
        uiText(entry.title)+" "+uiText(entry.subtitle)
    }.toMutableMap()
    localizedLabels[SettingsCategory.APPEARANCE]=localizedLabels.getValue(SettingsCategory.APPEARANCE)+" "+uiText("App language")+" "+uiText("Language")+" "+uiText("App font")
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
        if(categories.isEmpty())Text(uiText("No matching settings"),Modifier.padding(vertical=24.dp),
            color=Muted,fontSize=14.sp)
        if(compact)Text("Vesper · "+BuildConfig.VERSION_NAME,Modifier.padding(start=4.dp,top=14.dp),color=Muted,fontSize=12.sp)
    }
    if(!compact)Text("Vesper · "+BuildConfig.VERSION_NAME,Modifier.padding(start=4.dp),color=Muted,fontSize=12.sp)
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
                    if(query.isEmpty())Text(uiText("Search settings"),style=style.copy(color=Muted),
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    field()
                }
                Box(Modifier.width(40.dp).fillMaxHeight(),contentAlignment=Alignment.Center) {
                    if(query.isNotEmpty())IconButton(onClick={onQuery("")},modifier=Modifier.size(40.dp)) {
                        Icon(SettingsIcons.Close,uiText("Clear settings search"),Modifier.size(20.dp),tint=Muted)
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
    SettingsGroup("Streaming cache") {
        val current=stats
        Text("Experimental cache for eligible streams. Off by default. Downloads are separate.",
            Modifier.padding(horizontal=12.dp),color=Muted,fontSize=13.sp,lineHeight=18.sp)
        if(current==null)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
        else {
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text(formatBytes(current.bytes)+" cached",color=Ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                Text(if(current.limitMb==0)"Off" else "${current.limitMb} MB",color=Muted,fontSize=12.sp)
            }
            if(current.limitMb>0) {
                Text(formatBytes(current.hitBytes)+" read from cache · "+formatBytes(current.upstreamBytes)+" from source",
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
                if(current.fallbackCount>0)Text("Cache fallback: "+current.fallbackCount,
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
                if(!current.available)Text("Cache storage unavailable. Playback uses the source.",
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
            }
            if(current.limitMb>0)LinearProgressIndicator(progress={(current.bytes/(current.limitMb*1048576f)).coerceIn(0f,1f)},
                modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp),color=Accent)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                AUDIO_CACHE_LIMITS.forEach{limit->
                    GlassChoiceChip(selected=current.limitMb==limit,
                        onClick={if(!busy){busy=true;scope.launch{try{stats=withContext(Dispatchers.IO){cache.setLimit(limit);cache.stats()}}finally{busy=false}}}},
                        label={Text(if(limit==0)"Off" else if(limit==1024)"1 GB" else "${limit} MB",fontSize=11.sp)})
                }
            }
            SettingsLink("Clear streaming cache",if(current.clearing)"Finishes when active readers close" else "Remove temporary audio; keep downloads") {
                if(!busy){busy=true;scope.launch{try{stats=withContext(Dispatchers.IO){cache.clear();cache.stats()}}finally{busy=false}}}
            }
        }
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
