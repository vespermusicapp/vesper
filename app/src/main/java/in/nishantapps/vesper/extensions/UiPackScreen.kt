package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.Screen
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.ActiveAudioQuality
import `in`.nishantapps.vesper.playback.PlaybackOrigin
import `in`.nishantapps.vesper.playback.PlaybackQualitySelection
import `in`.nishantapps.vesper.playback.StreamChoice
import `in`.nishantapps.vesper.playback.StreamOption
import `in`.nishantapps.vesper.ui.components.rememberHapticSliderChange
import `in`.nishantapps.vesper.ui.components.Cover
import `in`.nishantapps.vesper.ui.components.RecordIcons
import `in`.nishantapps.vesper.core.model.SongMenuTarget
import `in`.nishantapps.vesper.data.home.homeKey
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import `in`.nishantapps.vesper.data.home.homeSections

internal fun Screen.uiRoute(): UiRoute? = when (this) {
    Screen.HOME -> UiRoute.HOME
    Screen.SEARCH -> UiRoute.SEARCH
    Screen.LIBRARY -> UiRoute.DOWNLOADS
    Screen.PLAYER -> UiRoute.PLAYER
    else -> null
}

private class UiRow(
    val id: String,
    val title: String,
    val artist: String = "",
    val section: String = "",
    val open: (() -> Unit)? = null,
    val play: (() -> Unit)? = null,
    val quality: (() -> Unit)? = null,
    val artwork: Record? = null
)

private data class UiPlayback(
    val title: String, val artist: String, val playing: Boolean, val progress: Float,
    val canSeek: Boolean, val toggle: () -> Unit, val next: () -> Unit,
    val previous: () -> Unit, val seek: (Float) -> Unit,
    val artwork: Record, val like: () -> Unit, val shuffle: () -> Unit, val repeat: () -> Unit,
    val liked: Boolean, val shuffled: Boolean, val repeating: Boolean
)

private data class UiSearch(val query: String, val status: String, val edit: (String) -> Unit, val submit: () -> Unit)

private class UiScope(
    val assets: Map<String, ByteArray>,
    val playback: UiPlayback?,
    val search: UiSearch?,
    val navigate: (UiAction) -> Unit
) {
    fun text(value: UiText, row: UiRow?): String = when (value) {
        is UiText.Literal -> value.value
        is UiText.Binding -> when (value.value) {
            UiBinding.TITLE -> row?.title.orEmpty()
            UiBinding.ARTIST -> row?.artist.orEmpty()
            UiBinding.SECTION -> row?.section.orEmpty()
            UiBinding.STATUS -> search?.status.orEmpty()
            UiBinding.PLAYBACKTITLE -> playback?.title.orEmpty()
            UiBinding.PLAYBACKARTIST -> playback?.artist.orEmpty()
            UiBinding.PLAYPAUSE -> if (playback?.playing == true) "Pause" else "Play"
        }
    }

    fun action(action: UiAction, row: UiRow?): (() -> Unit)? = when (action) {
        UiAction.OPEN -> row?.open
        UiAction.PLAY -> row?.play
        UiAction.CHOOSEQUALITY -> row?.quality
        UiAction.TOGGLE -> playback?.toggle
        UiAction.NEXT -> playback?.next
        UiAction.PREVIOUS -> playback?.previous
        UiAction.SHUFFLE -> playback?.shuffle
        UiAction.REPEAT -> playback?.repeat
        UiAction.LIKE -> playback?.like
        else -> { { navigate(action) } }
    }
}

@Composable
internal fun UiPackScreen(
    pack: UiPack, route: UiRoute, model: RoomModel, top: Dp, bottom: Dp
) {
    if (!FeatureFlags.EXTENSIONS) return
    val screen = pack.screens.getValue(route)
    val sources = screen.children.filterIsInstance<UiNode.ListRows>().map { it.source }.toSet()
    val maySearch = "search" in pack.permissions
    var input by remember(pack.id) { mutableStateOf("") }
    var submitted by remember(pack.id) { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val hasHome = UiSource.HOME in sources && "home" in pack.permissions
    LaunchedEffect(model, route, hasHome, model.source, model.youtubeAccountRevision) {
        if (route == UiRoute.HOME) model.markStartupHomeDrawn()
        if (hasHome && model.includesYouTube) {
            model.loadRemoteHome()
            model.loadRemoteExplore()
        }
    }
    LaunchedEffect(model, submitted, maySearch, model.youtubeAccountRevision) {
        if (maySearch && submitted.isNotBlank()) model.loadRemoteSearch(submitted, null)
    }

    fun rows(records: List<Record>, section: String = "") =
        records.filterNot { it.isDemo }.distinctBy { it.id }.map { record ->
            UiRow(record.id, record.title, record.artist, section,
                open = { model.open(record) }, play = { model.play(record) }, artwork = record)
        }

    val homeRows by remember(model, pack, hasHome) {
        derivedStateOf {
            if (!hasHome) emptyList() else {
                val sections = homeSections(model).associateBy { it.homeKey() }
                val prefs = model.homePreferences
                val privateIds = if ("downloads" in pack.permissions) emptySet() else model.appDownloadedIds
                prefs.ordered(sections.keys.toList()).filterNot { it in prefs.hidden }.flatMap { id ->
                    val section = sections.getValue(id)
                    rows(section.records.filterNot { it.id in privateIds }, section.title)
                }
            }
        }
    }
    val downloads by remember(model, pack, sources) {
        derivedStateOf {
            if ("downloads" in pack.permissions && UiSource.DOWNLOADS in sources) rows(model.downloadedRecords)
            else emptyList()
        }
    }
    val searchMatches = submitted.isNotBlank() && submitted == model.displayedSearchQuery &&
        model.displayedSearchKind == null && model.displayedSearchFilter == null
    val localMatches = if (maySearch && submitted.isNotBlank()) {
        val downloadedIds = if ("downloads" in pack.permissions) emptySet() else model.appDownloadedIds
        model.localRecords.filter { record ->
            record.id !in downloadedIds && (record.title.contains(submitted, ignoreCase = true) ||
                record.artist.contains(submitted, ignoreCase = true))
        }
    } else emptyList()
    val searchRows = if (maySearch && UiSource.SEARCH in sources) {
        rows(localMatches + if (searchMatches) model.remoteSearch else emptyList())
    } else emptyList()

    val current = model.currentRecord?.takeUnless { it.isDemo }
    val track = current?.tracks?.getOrNull(model.trackIndex)
    val playback = if ("playback" in pack.permissions && current != null && track != null) {
        val duration = model.duration.coerceAtLeast(0)
        val song = SongMenuTarget(current, track).song
        UiPlayback(track.title, track.artist ?: current.artist, model.playing,
            if (duration > 0) (model.position.toDouble() / duration).coerceIn(0.0, 1.0).toFloat() else 0f,
            duration > 0, model::toggle, model::next, model::previous, model::seek,
            current, { model.toggleLike(song) }, model::toggleShuffle, model::toggleRepeat,
            song.id in model.liked, model.shuffle, model.repeat)
    } else null
    val quality = if ("quality" in pack.permissions && UiSource.QUALITIES in sources) {
        uiQualityRows(model, track?.id)
    } else emptyList()
    val search = if (maySearch) UiSearch(
        query = input,
        status = when {
            submitted.isBlank() -> ""
            searchMatches && model.remoteSearchLoading -> stringResource(R.string.ui_searching)
            searchMatches && model.remoteSearchError != null && searchRows.isEmpty() -> stringResource(R.string.ui_search_unavailable)
            searchRows.isEmpty() && (searchMatches || !model.includesYouTube) -> stringResource(R.string.ui_no_matching_results)
            else -> ""
        },
        edit = { input = it.take(200) },
        submit = { submitted = input.trim(); focus.clearFocus() }
    ) else null
    val scope = UiScope(pack.assets, playback, search) { action ->
        when (action) {
            UiAction.HOME -> model.navigate(Screen.HOME)
            UiAction.SEARCH -> model.navigate(Screen.SEARCH)
            UiAction.DOWNLOADS -> model.navigate(Screen.LIBRARY)
            UiAction.PLAYER -> model.showPlayer()
            else -> Unit
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().imePadding().packBackground(screen.background, screen.glow),
        contentPadding = PaddingValues(
            start = (16 + screen.padding).dp, end = (16 + screen.padding).dp,
            top = top + screen.padding.dp, bottom = bottom + screen.padding.dp + 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(screen.gap.dp),
        horizontalAlignment = if (screen.centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        if (route == UiRoute.PLAYER) item(key = "back") {
            if (screen.glow == null) TextButton(onClick = { model.back() }) { Text(stringResource(R.string.ui_back)) }
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { model.back() }, modifier = Modifier.uiGlass(CircleShape)) {
                    Icon(RecordIcons.Back, stringResource(R.string.ui_back), tint = Color.White)
                }
                Text(stringResource(R.string.ui_now_playing), Modifier.weight(1f), color = Color.White,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.width(48.dp))
            }
        }
        screen.children.forEachIndexed { index, node ->
            if (node is UiNode.ListRows) {
                val items = when (node.source) {
                    UiSource.HOME -> homeRows
                    UiSource.DOWNLOADS -> downloads
                    UiSource.SEARCH -> searchRows
                    UiSource.QUALITIES -> quality
                }
                val visible = items.drop(node.offset).let { rows -> node.limit?.let(rows::take) ?: rows }
                itemsIndexed(visible, key = { position, row -> "$index:$position:${row.id}" }) { _, row ->
                    UiPackNode(node.row, scope, row)
                }
            } else item(key = "component:$index") {
                UiPackNode(node, scope, null)
            }
        }
    }
}

@Composable
private fun uiQualityRows(model: RoomModel, trackId: String?): List<UiRow> {
    val active by ActiveAudioQuality.current.collectAsState()
    val listing by PlaybackQualitySelection.options.collectAsState()
    val busy by PlaybackQualitySelection.busy.collectAsState()
    val current = active?.takeIf { it.trackId == trackId && it.origin != PlaybackOrigin.LOCAL }
    DisposableEffect(current?.trackId) {
        val requested = current?.trackId
        if (requested != null) PlaybackQualitySelection.requestedTrack.value = requested
        onDispose {
            if (requested != null && PlaybackQualitySelection.requestedTrack.value == requested) {
                PlaybackQualitySelection.requestedTrack.value = null
            }
        }
    }
    if (current == null || listing.trackId != current.trackId) return emptyList()
    val lossless = if (listing.losslessAvailable) listOf(StreamOption(StreamChoice.LOSSLESS, "FLAC")) else emptyList()
    return (lossless + listing.options).mapIndexed { index, option ->
        UiRow(index.toString(), option.label, quality = {
            if (!busy) model.selectStreamingQuality(option)
        })
    }
}

private fun Modifier.packBackground(base: Long?, glow: Long?): Modifier {
    if (glow == null) return if (base == null) this else background(Color(base))
    return background(Brush.verticalGradient(listOf(Color(base ?: 0xFF122746), Color(glow), Color(base ?: 0xFF122746))))
        .background(Brush.radialGradient(listOf(Color(0x476DC9FF), Color.Transparent), center = Offset.Zero))
}

private fun Modifier.uiGlass(shape: androidx.compose.ui.graphics.Shape): Modifier = clip(shape)
    .background(Brush.linearGradient(listOf(Color(0x3DFFFFFF), Color(0x0AFFFFFF))))
    .border(1.dp, Color(0x33FFFFFF), shape)

@Composable
private fun UiPackNode(node: UiNode, scope: UiScope, row: UiRow?, placement: Modifier = Modifier) {
    when (node) {
        is UiNode.Group -> {
            val decorated = if (node.glass) placement.uiGlass(RoundedCornerShape(18.dp)) else placement
            val modifier = decorated.packBackground(node.background, node.glow).padding(node.padding.dp)
            if (node.horizontal) Row(modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(node.gap.dp,
                    if (node.centered) Alignment.CenterHorizontally else Alignment.Start),
                verticalAlignment = Alignment.CenterVertically) {
                node.children.forEach {
                    val child = if (it is UiNode.Group && it.expand) Modifier.weight(1f) else Modifier
                    UiPackNode(it, scope, row, child)
                }
            } else Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(node.gap.dp),
                horizontalAlignment = if (node.centered) Alignment.CenterHorizontally else Alignment.Start) {
                node.children.forEach { UiPackNode(it, scope, row) }
            }
        }
        is UiNode.Text -> Text(scope.text(node.value, row), fontSize = node.size.sp,
            color = node.color?.let { Color(it) } ?: MaterialTheme.colorScheme.onSurface,
            fontWeight = if (node.bold) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        is UiNode.Button -> UiPackButton(node, scope, row)
        is UiNode.Search -> scope.search?.let { search ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(search.query, search.edit, modifier = Modifier.weight(1f),
                    singleLine = true, label = { Text(node.label) })
                Button(onClick = search.submit, enabled = search.query.isNotBlank()) { Text(stringResource(R.string.ui_search)) }
            }
        }
        is UiNode.Seek -> scope.playback?.let {
            if (node.arc) PackSeekArc(it) else Slider(value = it.progress, onValueChange = rememberHapticSliderChange(it.progress,onValueChange=it.seek), enabled = it.canSeek)
        }
        is UiNode.Artwork -> {
            val artwork = if (node.player) scope.playback?.artwork else row?.artwork
            if (artwork != null) Cover(artwork, Modifier.size(node.size.dp)
                .clip(RoundedCornerShape(node.radius.dp)), decodeSize = node.size.dp)
        }
        is UiNode.Image -> {
            val data = scope.assets[node.asset]
            val image = remember(data) {
                data?.let {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(it, 0, it.size, bounds)
                    if (bounds.outWidth in 1..512 && bounds.outHeight in 1..512 &&
                        bounds.outMimeType in setOf("image/png", "image/jpeg")) {
                        BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                    } else null
                }
            }
            if (image != null) Image(image, node.description, Modifier.fillMaxWidth().heightIn(max = 260.dp),
                contentScale = ContentScale.Fit)
        }
        is UiNode.ListRows -> Unit // All data lists render as lazy items in the screen.
    }
}


@Composable
private fun UiPackButton(node: UiNode.Button, scope: UiScope, row: UiRow?) {
    val action = scope.action(node.action, row)
    val label = scope.text(node.label, row)
    val control = scope.playback
    if (node.style == UiButtonStyle.DEFAULT || node.style == UiButtonStyle.PILL) {
        val glass = node.style == UiButtonStyle.PILL
        Button(onClick = { action?.invoke() }, enabled = action != null,
            colors = if (glass) ButtonDefaults.buttonColors(containerColor = Color(0x30FFFFFF),
                contentColor = Color.White) else ButtonDefaults.buttonColors()) { Text(label) }
        return
    }
    val icon = when (node.action) {
        UiAction.OPEN -> RecordIcons.Chevron
        UiAction.TOGGLE -> if (control?.playing == true) RecordIcons.Pause else RecordIcons.Play
        UiAction.NEXT -> RecordIcons.Next
        UiAction.PREVIOUS -> RecordIcons.Previous
        UiAction.SEARCH -> RecordIcons.Search
        UiAction.DOWNLOADS -> RecordIcons.Library
        UiAction.HOME -> RecordIcons.Home
        UiAction.SHUFFLE -> RecordIcons.Shuffle
        UiAction.REPEAT -> RecordIcons.Repeat
        UiAction.LIKE -> if (control?.liked == true) RecordIcons.HeartFilled else RecordIcons.Heart
        UiAction.CHOOSEQUALITY -> RecordIcons.More
        UiAction.PLAY, UiAction.PLAYER -> RecordIcons.Play
    }
    val selected = when (node.action) {
        UiAction.LIKE -> control?.liked == true
        UiAction.SHUFFLE -> control?.shuffled == true
        UiAction.REPEAT -> control?.repeating == true
        else -> false
    }
    val orb = node.style == UiButtonStyle.ORB
    val surface = if (orb) Modifier.size(88.dp).clip(CircleShape)
        .background(Brush.radialGradient(listOf(Color.White, Color(0xFFC29EFF), Color(0x5B853CFF), Color(0x31EBC9FF))))
        .border(1.dp, Color(0x63FFFFFF), CircleShape)
    else Modifier.size(42.dp).uiGlass(CircleShape)
    IconButton(onClick = { action?.invoke() }, enabled = action != null, modifier = surface) {
        val tint = when {
            action == null -> Color.White.copy(alpha = .42f)
            orb -> Color(0xFF271344)
            selected -> Color(0xFFF2A6FF)
            else -> Color.White
        }
        Icon(icon, label, Modifier.size(if (orb) 35.dp else 18.dp), tint = tint)
    }
}

@Composable
private fun PackSeekArc(playback: UiPlayback) {
    val onSeek=rememberHapticSliderChange(playback.progress,onValueChange=playback.seek)
    val modifier = if (!playback.canSeek) Modifier else Modifier
        .pointerInput(Unit) {
            detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures { change, _ ->
                onSeek((change.position.x / size.width).coerceIn(0f, 1f))
            }
        }
    Canvas(Modifier.fillMaxWidth().height(86.dp).then(modifier).semantics {
        contentDescription = appText(R.string.ui_playback_position)
        progressBarRangeInfo = ProgressBarRangeInfo(playback.progress, 0f..1f)
        if (playback.canSeek) setProgress { onSeek(it.coerceIn(0f, 1f)); true } else disabled()
    }) {
        val padding = 8.dp.toPx()
        val origin = Offset(padding, padding)
        val bounds = Size(size.width - 2 * padding, 2 * (size.height - padding))
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        val sweep = 150f
        val start = 195f
        drawArc(Color(0xCFEDE0FF), start, sweep, false, origin, bounds, style = stroke)
        drawArc(Color(0xFF281343), start, sweep * playback.progress, false, origin, bounds, style = stroke)
        val angle = (start + sweep * playback.progress) * PI.toFloat() / 180f
        drawCircle(Color.White, 6.dp.toPx(), Offset(
            origin.x + bounds.width * (1 + cos(angle)) / 2,
            origin.y + bounds.height * (1 + sin(angle)) / 2
        ))
    }
}
