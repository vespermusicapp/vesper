package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import `in`.nishantapps.vesper.ui.components.rememberHapticSliderChange
import `in`.nishantapps.vesper.ui.components.RecordIcons
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.Screen
import `in`.nishantapps.vesper.core.model.SongMenuTarget
import `in`.nishantapps.vesper.core.model.forQueueTrack
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.ActiveAudioQuality
import `in`.nishantapps.vesper.ui.components.Cover
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.glass
import `in`.nishantapps.vesper.data.home.homeKey
import `in`.nishantapps.vesper.data.home.homeSections
import `in`.nishantapps.vesper.ui.player.PlayerLyrics
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Muted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun rememberExecutableExtensions(): List<ExecutableExtension> {
    if (!FeatureFlags.EXTENSIONS) return emptyList()
    val context = LocalContext.current.applicationContext
    LaunchedEffect(context) { ExecutableStore.initialize(context) }
    val items by ExecutableStore.items.collectAsState()
    return items
}

internal fun Screen.executableRoute() = when (this) {
    Screen.HOME, Screen.SEARCH, Screen.LIBRARY, Screen.PLAYER -> name.lowercase()
    else -> null
}

private data class HostEvent(val revision: Long, val id: String, val argument: Any?, val canCommand: Boolean)

private class ScreenBridge(private val m: RoomModel, private val extension: ExecutableExtension,
                           private val route: String, private val openPanel: (String) -> Unit) {
    private val permissions = extension.manifest.permissions
    private var visibleRecords: Map<String, Record> = emptyMap()
    private var query = ""
    private val recordKeys = linkedMapOf<String,String>()
    private var nextRecordKey = 0L
    private var presentedTrack: String? = null
    private var presentedQueue = emptyMap<Int,String>()
    private var renderingTrack: String? = null
    private var renderingQueue = emptyMap<Int,String>()
    fun rememberPresentedFrame() {
        presentedTrack = renderingTrack
        presentedQueue = renderingQueue
    }
    private fun sameTrack() = presentedTrack != null &&
        presentedTrack == m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id
    private fun validQueueIndex(index: Int) = sameTrack() && index > m.trackIndex &&
        presentedQueue[index] != null && presentedQueue[index] == m.currentRecord?.tracks?.getOrNull(index)?.id
    fun permits(value: String) = value in permissions
    fun trackArtwork(): Record? = if (!permits("playback.read")) null else
        m.currentRecord?.let { record -> record.tracks.getOrNull(m.trackIndex)?.let { record.forQueueTrack(it) } }

    fun recordArtwork(key: String): Record? = visibleRecords[key]

    fun snapshot(): JSONObject {
        val out = JSONObject().put("route",route)
        val current = m.currentRecord
        renderingTrack = current?.tracks?.getOrNull(m.trackIndex)?.id
        renderingQueue = current?.tracks?.mapIndexed { index,track -> index to track.id }?.toMap().orEmpty()
        if (permits("playback.read")) {
            val record = m.currentRecord
            val track = record?.tracks?.getOrNull(m.trackIndex)
            val playback = JSONObject().put("playing",m.playing).put("buffering",m.buffering)
                .put("position",m.position.coerceAtLeast(0)).put("duration",m.duration.coerceAtLeast(0))
                .put("shuffle",m.shuffle).put("repeat",m.repeat).put("repeatOne",m.repeatOne)
            if (record != null && track != null) {
                playback.put("track",JSONObject().put("title",track.title.take(180)).put("artist",(track.artist ?: record.artist).take(180))
                    .put("liked",SongMenuTarget(record,track).song.id in m.liked))
                val format = ActiveAudioQuality.current.value?.takeIf { it.trackId == track.id }
                if (format != null) playback.put("audio",JSONObject().put("codec",format.codec).put("bitrate",format.bitrateKbps)
                    .put("sampleRate",format.sampleRateHz))
                val queue = JSONArray()
                record.tracks.drop(m.trackIndex + 1).take(30).forEachIndexed { index,t ->
                    queue.put(JSONObject().put("index",m.trackIndex+1+index).put("title",t.title.take(180))
                        .put("artist",(t.artist ?: record.artist).take(180)))
                }
                playback.put("queue",queue)
            }
            out.put("playback",playback)
        }
        val homeGroups = if (route == "home" && permits("library.read"))
            homeSections(m).filter { it.records.isNotEmpty() } else emptyList()
        val sectionsById = linkedMapOf<String, MutableSet<String>>()
        homeGroups.forEach { section -> section.records.forEach { r ->
            sectionsById.getOrPut(r.id) { linkedSetOf() }.add(section.title.take(80))
        } }
        val records = when {
            route == "home" && permits("library.read") -> {
                val prefs = m.homePreferences
                val sections = homeSections(m).associateBy { it.homeKey() }
                m.recentlyPlayedSongs.take(8) + prefs.ordered(sections.keys.toList()).filterNot { it in prefs.hidden }
                    .flatMap { sections.getValue(it).records }.filterNot { it.id in m.appDownloadedIds }
            }
            route == "library" && permits("library.read") -> m.localRecords
            route == "search" && permits("search") && query.isNotBlank() -> {
                val local = if (permits("library.read")) m.localRecords.filter { it.title.contains(query,true) || it.artist.contains(query,true) } else emptyList()
                val online = if (m.displayedSearchQuery == query) m.remoteSearch else emptyList()
                local + online
            }
            else -> emptyList()
        }.filterNot { it.isDemo }.distinctBy { it.id }.take(40)
        // Opaque per-frame keys: no file URIs, remote stream URLs or account identifiers.
        // Reuse keys for the same record, never repurpose keys after a refresh.
        recordKeys.keys.retainAll(records.map { it.id }.toSet())
        visibleRecords = records.associateBy { r -> recordKeys.getOrPut(r.id) { "record-" + nextRecordKey++ } }
        out.put("records",JSONArray().apply {
            visibleRecords.forEach { (key,r) -> put(JSONObject().put("key",key).put("title",r.title.take(160)).put("artist",r.artist.take(160))
                .put("sections",JSONArray(sectionsById[r.id]?.toList().orEmpty()))) }
        })
        if (permits("search")) out.put("searchQuery",query).put("searching",m.remoteSearchLoading)
        return out
    }

    suspend fun command(command: ExtensionCommand) {
        val arg = command.argument
        when (command.action) {
            "playback.toggle", "playback.next", "playback.previous", "playback.shuffle", "playback.repeat",
            "playback.like", "playback.seek", "queue.play", "queue.remove" -> {
                require(permits("playback.control"))
                when (command.action) {
                    "playback.toggle" -> m.toggle()
                    "playback.next" -> m.next()
                    "playback.previous" -> m.previous()
                    "playback.shuffle" -> m.toggleShuffle()
                    "playback.repeat" -> m.toggleRepeat()
                    "playback.like" -> if (sameTrack()) m.currentRecord?.let { r -> r.tracks.getOrNull(m.trackIndex)?.let { m.toggleLike(SongMenuTarget(r,it).song) } }
                    "playback.seek" -> (arg as? Number)?.toDouble()?.takeIf { it.isFinite() && m.duration > 0 && sameTrack() }
                        ?.let { m.seek((it / m.duration).coerceIn(0.0,1.0).toFloat()) }
                    "queue.play" -> (arg as? Number)?.toInt()?.takeIf(::validQueueIndex)?.let { m.playQueueIndex(it) }
                    "queue.remove" -> (arg as? Number)?.toInt()?.takeIf(::validQueueIndex)?.let { m.removeQueueItem(it) }
                }
            }
            "record.open", "record.play" -> {
                require(permits("library.control"))
                val record = visibleRecords[arg as? String ?: return] ?: return
                if (command.action == "record.play") m.play(record) else m.open(record)
            }
            "search.submit" -> {
                require(permits("search") && route == "search")
                query = (arg as? String)?.trim()?.take(160).orEmpty()
                if (query.isNotBlank() && m.includesYouTube) m.loadRemoteSearch(query,null)
            }
            "navigate" -> {
                require(permits("navigation"))
                when (arg) {
                    "home" -> m.navigate(Screen.HOME)
                    "search" -> m.navigate(Screen.SEARCH)
                    "library" -> m.navigate(Screen.LIBRARY)
                    "settings" -> m.navigate(Screen.SETTINGS)
                    "player" -> m.showPlayer()
                    "back" -> m.back()
                }
            }
            "panel" -> {
                require(permits("player.panels") && route == "player")
                when (arg) {
                    "queue" -> { m.loadRemotePlaybackContext(); openPanel("Queue") }
                    "quality" -> openPanel("Playback quality")
                    "settings" -> openPanel("Player settings")
                    "audio" -> openPanel("Playback settings")
                    "song" -> m.currentRecord?.let { r -> r.tracks.getOrNull(m.trackIndex)?.let { m.openSongMenu(r,it) } }
                }
            }
            else -> error("Unsupported extension command")
        }
    }
}

@Composable
internal fun ExecutableScreen(
    extension: ExecutableExtension, route: String, model: RoomModel, top: Dp, bottom: Dp,
    openPanel: (String) -> Unit, fallback: @Composable () -> Unit, onCustomChrome: (Boolean) -> Unit = {}
) {
    if (!FeatureFlags.EXTENSIONS) {
        fallback()
        return
    }
    val context = LocalContext.current
    val owner = context as? LifecycleOwner
    var foreground by remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _,_ -> foreground = owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    val panel by rememberUpdatedState(openPanel)
    val bridge = remember(extension,route,model) { ScreenBridge(model,extension,route) { panel(it) } }
    val events = remember(extension,route) { Channel<HostEvent>(capacity = 8) }
    var frame by remember(extension,route,foreground) { mutableStateOf<ExtensionFrame?>(null) }
    var revision by remember(extension,route,foreground) { mutableLongStateOf(0) }

    LaunchedEffect(extension,route,foreground) {
        if (!foreground) return@LaunchedEffect
        // Discard UI events from a prior session.
        while (events.tryReceive().isSuccess) {}
        try {
            if (route == "home") model.markStartupHomeDrawn()
            ExtensionRuntime.withSession(context) {
                evaluate(extension.bundle + "\n; 'loaded';")
                var event: HostEvent? = null
                while (isActive) {
                    val state = bridge.snapshot()
                    val current = event?.takeIf { it.revision == revision }
                    val eventJson = if (current == null) "null" else JSONObject().put("id",current.id)
                        .put("argument",current.argument ?: JSONObject.NULL).toString()
                    val raw = evaluate("globalThis.__vesperFrame(" + state.toString() + "," + eventJson + ")")
                    val decoded = ExecutableProtocol.parse(raw,current?.canCommand == true)
                    // Only a real input event may issue native commands; no autonomous playback.
                    if (current != null && current.canCommand) decoded.commands.forEach { bridge.command(it) }
                    bridge.rememberPresentedFrame()
                    frame = decoded
                    revision++
                    event = withTimeoutOrNull(500L) { events.receive() }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            frame = null
            model.message = appText(R.string.ui_extension_stopped_default_screen_restored)
            try { ExecutableStore.enable(context,extension.manifest.id,false) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Native fallback remains visible. */ }
        }
    }
    LaunchedEffect(extension,route) {
        if (route == "home" && bridge.permits("library.read") && model.includesYouTube) {
            model.loadRemoteHome(); model.loadRemoteExplore()
        }
    }
    val tree = frame?.root
    val generation = revision
    val customChrome = tree?.customChrome == true && foreground && route == "home" && bridge.permits("navigation")
    val reportChrome by rememberUpdatedState(onCustomChrome)
    LaunchedEffect(customChrome) { reportChrome(customChrome) }
    DisposableEffect(Unit) { onDispose { reportChrome(false) } }
    if (tree == null || !foreground) fallback()
    else {
        val background = tree.background?.takeIf { it.startsWith("#") }?.let { Color(android.graphics.Color.parseColor(it)) }
        val tint = tree.color?.let { Color(android.graphics.Color.parseColor(it)) } ?: Ink
        val dock = if (customChrome) tree.children.lastOrNull()?.takeIf { it.type == "dock" } else null
        val body = if (dock != null) tree.copy(children=tree.children.dropLast(1)) else tree
        val send: (String,Any?,Boolean)->Unit = { id,argument,canCommand ->
            events.trySend(HostEvent(generation,id,argument,canCommand))
        }
        Column(Modifier.fillMaxSize().then(if(background != null) Modifier.background(background) else Modifier)
            .imePadding().padding(start=16.dp,end=16.dp,
                top=(if(customChrome) WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() else top)+8.dp,
                bottom=bottom+12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (route == "player") IconButton(onClick={model.back()}) {
                    Icon(RecordIcons.Back,contentDescription=stringResource(R.string.ui_back),tint=tint)
                }
                ExtensionNodeView(body,bridge,model,Modifier.fillMaxWidth(),send)
            }
            if (dock != null) ExtensionNodeView(dock,bridge,model,Modifier.fillMaxWidth(),send)
        }
    }
}

private fun extensionIcon(name: String?) = when(name) {
    "play" -> RecordIcons.Play; "pause" -> RecordIcons.Pause
    "next" -> RecordIcons.Next; "previous" -> RecordIcons.Previous
    "heart" -> RecordIcons.Heart; "heart-filled" -> RecordIcons.HeartFilled
    "shuffle" -> RecordIcons.Shuffle; "repeat" -> RecordIcons.Repeat; "repeat-one" -> RecordIcons.RepeatOne
    "search" -> RecordIcons.Search; "more" -> RecordIcons.More; "back" -> RecordIcons.Back
    "queue" -> RecordIcons.Queue; "lyrics" -> RecordIcons.Lyrics; "settings" -> RecordIcons.Settings
    "audio" -> RecordIcons.Equalizer; "music" -> RecordIcons.Note; "download" -> RecordIcons.Download
    "sleep" -> RecordIcons.Sleep; "library" -> RecordIcons.Library; "home" -> RecordIcons.Home
    else -> null
}

private fun ExtensionNode.colorOr(default: Color) = color?.let { Color(android.graphics.Color.parseColor(it)) } ?: default
private fun ExtensionNode.childWidth(default: Modifier) = if(width > 0) Modifier.width(width.dp) else default

@Composable
private fun ExtensionNodeView(node: ExtensionNode, bridge: ScreenBridge, model: RoomModel, base: Modifier,
                              emit: (String,Any?,Boolean)->Unit) {
    var mod = base
    if (node.height > 0) mod = mod.height(node.height.dp)
    if (node.background == "glass") mod = mod.glass(node.radius)
    else node.background?.let { mod = mod.clip(RoundedCornerShape(node.radius.dp)).background(Color(android.graphics.Color.parseColor(it))) }
    mod = mod.padding(node.padding.dp)
    val tint = node.colorOr(if(node.secondary) Muted else Ink)
    val icon = extensionIcon(node.icon)
    val shape = RoundedCornerShape(node.radius.dp)
    val enabled = node.enabled && node.event != null
    when (node.type) {
        "column", "dock" -> Column(mod,verticalArrangement=Arrangement.spacedBy(node.gap.dp)) {
            node.children.forEachIndexed { index,child -> key(index) { ExtensionNodeView(child,bridge,model,child.childWidth(Modifier.fillMaxWidth()),emit) } }
        }
        "row" -> Row(mod, horizontalArrangement=Arrangement.spacedBy(node.gap.dp), verticalAlignment=Alignment.CenterVertically) {
            node.children.forEachIndexed { index,child -> key(index) { ExtensionNodeView(child,bridge,model,if(child.width>0) Modifier.width(child.width.dp) else Modifier.weight(1f),emit) } }
        }
        "hscroll" -> Row(mod.horizontalScroll(rememberScrollState()),
            horizontalArrangement=Arrangement.spacedBy(node.gap.dp),verticalAlignment=Alignment.Top) {
            node.children.forEachIndexed { index,child -> key(index) {
                ExtensionNodeView(child,bridge,model,Modifier.width((if(child.width>0)child.width else 120).dp),emit)
            } }
        }
        "box" -> Box(mod,contentAlignment=Alignment.Center) { node.children.forEachIndexed { index,child -> key(index) { ExtensionNodeView(child,bridge,model,child.childWidth(Modifier.fillMaxWidth()),emit) } } }
        "text" -> Text(node.text,mod,color=tint,fontSize=node.size.sp,
            maxLines=if(node.maxLines>0)node.maxLines else Int.MAX_VALUE,overflow=TextOverflow.Ellipsis,
            textAlign=when(node.align) { "center" -> TextAlign.Center; "end" -> TextAlign.End; else -> TextAlign.Start },
            fontWeight=if(node.bold)FontWeight.Bold else FontWeight.Normal)
        "button" -> {
            val click = { node.event?.let { emit(it,null,true) }; Unit }
            if (node.background == null && node.color == null && icon == null) {
                GlassActionButton(click,mod,enabled=enabled) {
                    Text(node.text,color=if(node.selected) MaterialTheme.colorScheme.primary else Ink,maxLines=2)
                }
            } else {
                Box(mod.defaultMinSize(minHeight=40.dp).clip(shape).clickable(enabled=enabled,role=Role.Button,onClick=click)
                    .then(if(icon != null && node.text.isNotBlank()) Modifier.semantics { contentDescription=node.text } else Modifier),
                    contentAlignment=Alignment.Center) {
                    if (icon != null) Icon(icon,contentDescription=null,tint=tint.copy(alpha=if(enabled)1f else .45f),modifier=Modifier.size(node.size.dp))
                    else Text(node.text,color=tint.copy(alpha=if(enabled)1f else .45f),fontSize=node.size.sp,
                        fontWeight=if(node.bold)FontWeight.Bold else FontWeight.Normal,maxLines=if(node.maxLines>0)node.maxLines else 2,
                        overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
                }
            }
        }
        "slider" -> {
            var draft by remember(node.event) { mutableStateOf<Float?>(null) }
            Slider(value=(draft ?: node.value).coerceIn(0f,node.max),
                onValueChange=rememberHapticSliderChange(draft ?: node.value,0f..node.max){draft=it},modifier=mod,
                enabled=enabled,valueRange=0f..node.max,
                colors=if(node.color != null) SliderDefaults.colors(thumbColor=tint, activeTrackColor=tint, inactiveTrackColor=tint.copy(alpha=.22f)) else SliderDefaults.colors(),
                onValueChangeFinished={
                    draft?.let { value -> node.event?.let { emit(it,value,true) } }; draft=null
                })
        }
        "input" -> {
            var local by remember(node.event) { mutableStateOf(node.text) }
            OutlinedTextField(local,{ v -> local=v.take(160); node.event?.let { emit(it,local,false) } },
                modifier=mod,enabled=enabled,singleLine=true)
        }
        "artwork" -> {
            val art = if(node.artworkKey != null) bridge.recordArtwork(node.artworkKey) else bridge.trackArtwork()
            val artMod = mod.aspectRatio(1f).clip(shape).then(if(enabled) Modifier.clickable(role=Role.Button) {
                node.event?.let { emit(it,null,true) }
            } else Modifier)
            if (art != null) Cover(art,artMod,description=art.title)
            else Box(artMod.background(Color(0xfff4d9df)),contentAlignment=Alignment.Center) {
                Icon(RecordIcons.Note,contentDescription=stringResource(R.string.ui_no_artwork),tint=Color(0xff8f5663),modifier=Modifier.size(32.dp))
            }
        }
        "spacer" -> Spacer(mod.height(if(node.height>0)node.height.dp else node.gap.dp))
        "divider" -> HorizontalDivider(mod,color=Muted.copy(alpha=.25f))
        "lyrics" -> if (bridge.permits("playback.read")) {
            val track = model.currentRecord?.tracks?.getOrNull(model.trackIndex)
            LaunchedEffect(track?.id,model.duration) {
                if (track != null) { model.loadRemotePlaybackContext(); model.loadTranscript(); model.loadSyncedLyrics(); model.loadWordLyrics() }
            }
            DisposableEffect(Unit) { onDispose { model.cancelWordLyricsLookup() } }
            PlayerLyrics(model,mod.height(if(node.height>0)node.height.dp else 320.dp),visible=true)
        }
    }
}
