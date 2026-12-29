package `in`.nishantapps.vesper.sandbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import `in`.nishantapps.vesper.core.model.playsDirectlyOnTap
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.forQueueTrack
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.Cover
import vesper.pack.Layout
import vesper.pack.Kind

internal data class NowPlaying(val name: String, val style: Layout)

@Composable
internal fun PackScreens(snapshot: NowPlaying, room: RoomModel, openPlayer: Boolean,
    consumed: () -> Unit, managePacks: () -> Unit) {
    val style = snapshot.style
    var stack by rememberSaveable { mutableStateOf(listOf("Home")) }
    val tab = stack.last()
    val states = rememberSaveableStateHolder()
    fun push(page: String) {
        stack = stack.openLabPage(page)
    }
    fun back() {
        if (tab == "Detail") room.back()
        stack = stack.backInLab()
    }
    fun select(page: String) {
        if (page == tab) return
        if (page == "Player" || page == "Lyrics") push(page)
        else {
            if ("Detail" in stack) room.back()
            push(page)
        }
    }
    LaunchedEffect(openPlayer) {
        if (openPlayer) { push("Player"); consumed() }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(room.message) {
        room.message?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            room.message = null
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val fg = Color(style.foreground)
    val bg = Color(style.background)
    val accent = Color(style.accent)
    val scheme = if (bg.luminance() < .5f) darkColorScheme() else lightColorScheme()
    BackHandler(stack.size > 1 || (tab != "Player" && tab != "Home")) { back() }
    MaterialTheme(colorScheme = scheme.copy(primary = accent, onPrimary = bg,
        background = bg, onBackground = fg, surface = bg, onSurface = fg)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Crossfade(tab, Modifier.weight(1f), tween(style.transitionMs), label = "page") { page ->
                    states.SaveableStateProvider(page) {
                        when (page) {
                            "Player" -> EditablePlayer(snapshot, { push("Queue") }) { PlayerPage(it, room) }
                            "Queue" -> QueuePage(room, style, ::back)
                            else -> RenderTree(style.pages, style) {
                                when (page) {
                                    "Detail" -> DetailPage(room, style, ::back) { push("Queue") }
                                    "Lyrics" -> LyricsPage(room)
                                    else -> CollectionPage(page, style, room, query, { query = it }, managePacks) { record ->
                                        if (record.playsDirectlyOnTap()) room.play(record)
                                        else {
                                            room.open(record)
                                            push("Detail")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (tab != "Player") MiniPlayer(room, style, { push("Player") }, { if (tab == "Queue") back() else push("Queue") }, tab == "Queue")
                HorizontalDivider(color = fg.copy(alpha = .14f))
                Row(Modifier.fillMaxWidth()) {
                    style.tabs.forEach { label ->
                        Box(Modifier.weight(1f).height(56.dp).clickable { select(label) }, Alignment.Center) {
                            Text(label, color = if (label == tab) accent else fg,
                                fontSize = 13.sp, fontWeight = if (label == tab) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerPage(style: Layout, m: RoomModel) {
    val record = m.currentRecord
    val track = record?.tracks?.getOrNull(m.trackIndex)
    val song = if (track != null) record.forQueueTrack(track) else null
    val accent = Color(style.accent)
    val fg = Color(style.foreground)
    val enabled = track != null
    val font by `in`.nishantapps.vesper.data.fonts.GoogleFontStore.active.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(context) { `in`.nishantapps.vesper.data.fonts.GoogleFontStore.initialize(context) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center) {
        RenderTree(style.player, style) { node ->
            when (node.kind) {
                Kind.TITLE -> Text(track?.title ?: "Pick a song", fontSize = style.titleSp.sp,
                    fontFamily = node.font(font?.family), lineHeight = (style.titleSp + 4).sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Kind.ARTIST -> if ("artist" in style.rows)
                    Text(track?.artist ?: song?.artist ?: "Browse Home or Search to start",
                        fontFamily = node.font(font?.family), color = fg.copy(alpha = .72f))
                Kind.ART -> Box(Modifier.coverGestures(node.extra, m, song)) {
                    Crossfade(song, animationSpec = tween(style.transitionMs), label = "cover") {
                        Artwork(it, "vinyl" in style.rows, style, m.playing, node.value)
                    }
                }
                Kind.TIMELINE -> if ("timeline" in style.rows) Timeline(m)
                Kind.PREV, Kind.NEXT, Kind.PLAY -> Transport(node, m, enabled, style)
                Kind.MARK -> PackIcon(node.points, accent)
                Kind.ACTIONS -> if ("actions" in style.rows)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        TextButton(m::toggleShuffle, enabled = enabled) { Text("Shuffle", color = if (m.shuffle) accent else fg) }
                        TextButton({ song?.let(m::toggleLike) }, enabled = enabled) {
                            Text(if (song?.id in m.liked) "Liked" else "Like")
                        }
                        TextButton(m::toggleRepeat, enabled = enabled) {
                            Text(if (m.repeatOne) "Repeat 1" else "Repeat", color = if (m.repeat || m.repeatOne) accent else fg)
                        }
                    }
                else -> Unit
            }
        }
        if (m.buffering) LinearProgressIndicator(Modifier.fillMaxWidth())
        m.remotePlaybackError?.let { Text(it, maxLines = 3) }
    }
}

@Composable
private fun Artwork(song: Record?, vinyl: Boolean, style: Layout, playing: Boolean, edge: Int) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(playing, style.rotationMs) {
        if (style.rotationMs == 0) angle.snapTo(0f)
        if (playing && style.rotationMs > 0) {
            while (true) {
                val remaining = (360f - angle.value) / 360f
                angle.animateTo(360f, tween((style.rotationMs * remaining).toInt(), easing = LinearEasing))
                angle.snapTo(0f)
            }
        }
    }
    val shape = if (vinyl) CircleShape else RoundedCornerShape(style.cornerDp.dp)
    Box(Modifier.fillMaxWidth().height(edge.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(edge.dp).graphicsLayer { rotationZ = angle.value }.clip(shape)
            .background(Brush.linearGradient(listOf(Color(style.accent), Color(style.background)))),
            contentAlignment = Alignment.Center) {
            if (vinyl) Canvas(Modifier.fillMaxSize().background(Color(0xff252532))) {
                repeat(24) { drawCircle(Color.White.copy(alpha = .09f), size.width * it / 48,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())) }
            }
            if (song != null) Cover(song, Modifier.fillMaxSize(if (vinyl) .64f else 1f).clip(shape), song.title)
            else Text("♪", fontSize = 68.sp)
        }
    }
}

@Composable
private fun Timeline(m: RoomModel) {
    val duration = m.duration.coerceAtLeast(0)
    var drag by remember(m.trackIndex, m.currentRecord?.id) { mutableStateOf<Float?>(null) }
    val fraction = drag ?: (m.position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    Column {
        Slider(fraction, { drag = it }, enabled = duration > 0,
            onValueChangeFinished = { drag?.let(m::seek); drag = null })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(time((fraction * duration).toLong()), fontSize = 12.sp)
            Text(time(duration), fontSize = 12.sp)
        }
    }
}

@Composable
private fun LyricsPage(m: RoomModel) {
    val track = m.currentRecord?.tracks?.getOrNull(m.trackIndex)
    if (track == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Play a song to see lyrics") }
        return
    }
    val id = track.id
    val nativeLoading = m.lyricsLoadingFor(id)
    val ready = m.duration > 0 || track.seconds > 0
    LaunchedEffect(id) {
        if (m.currentRecord?.remoteKind != null) {
            m.loadRemotePlaybackContext()
            m.loadTranscript()
        }
    }
    LaunchedEffect(id, nativeLoading, ready) { if (!nativeLoading && ready) m.loadSyncedLyrics() }
    LaunchedEffect(id, ready) { if (ready) m.loadWordLyrics() }
    val doc = m.playerLyricDocument(id)
    val list = rememberLazyListState()
    val current = doc.cues.indexOfLast { it.startOffsetMs <= m.position }
    LaunchedEffect(current, id) { if (current >= 0) list.animateScrollToItem((current - 1).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(24.dp)) {
        if (doc.cues.isEmpty()) item {
            Text(doc.plain.ifBlank {
                if (nativeLoading || m.syncedLoadingFor(id) || m.wordLyricsLoadingFor(id)) "Loading lyrics…" else "No lyrics available"
            }, fontSize = 22.sp, lineHeight = 32.sp)
        }
        itemsIndexed(doc.cues) { index, cue ->
            Text(cue.text, Modifier.fillMaxWidth().clickable { m.seekLyricTime(cue.startOffsetMs) }.padding(vertical = 12.dp),
                fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
                color = if (index == current) MaterialTheme.colorScheme.primary else LocalContentColor.current.copy(alpha = .6f))
        }
    }
}
