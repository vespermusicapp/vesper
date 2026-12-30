package `in`.nishantapps.vesper.extensions.unified

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.core.model.Screen
import `in`.nishantapps.vesper.core.model.SongMenuTarget
import `in`.nishantapps.vesper.core.model.forQueueTrack
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.ActiveAudioQuality
import `in`.nishantapps.vesper.ui.components.rememberHapticSliderChange
import `in`.nishantapps.vesper.ui.components.Cover
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Muted
import `in`.nishantapps.vesper.ui.components.RecordIcons
import `in`.nishantapps.vesper.ui.components.glass
import `in`.nishantapps.vesper.ui.player.PlayerLyrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Executes scoped feature actions declared in `features.json`.
 * Never bypasses manifest permission declarations.
 */
internal object UnifiedFeatureExecutor {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    fun execute(
        pkg: UnifiedExtensionPackage,
        action: UnifiedFeatureAction,
        model: RoomModel,
        openPanel: (String) -> Unit = {}
    ) {
        val required = action.requiredCapability
        if (required != null && required !in pkg.manifest.permissions) return
        if (action.kind == "workflow") {
            action.steps.forEach { step ->
                runSingle(pkg, step.action, step.argument, model, openPanel)
            }
            return
        }
        runSingle(pkg, action.kind, action.argument, model, openPanel)
    }

    private fun runSingle(
        pkg: UnifiedExtensionPackage,
        kind: String,
        argument: Any?,
        model: RoomModel,
        openPanel: (String) -> Unit
    ) {
        val perms = pkg.manifest.permissions
        when (kind) {
            "playback.toggle" -> if ("playback.control" in perms) model.toggle()
            "playback.next" -> if ("playback.control" in perms) model.next()
            "playback.previous" -> if ("playback.control" in perms) model.previous()
            "playback.shuffle" -> if ("playback.control" in perms) model.toggleShuffle()
            "playback.repeat" -> if ("playback.control" in perms) model.toggleRepeat()
            "playback.like" -> if ("playback.control" in perms) {
                model.currentRecord?.let { r ->
                    r.tracks.getOrNull(model.trackIndex)?.let { t ->
                        model.toggleLike(SongMenuTarget(r, t).song)
                    }
                }
            }
            "playback.seek" -> if ("playback.control" in perms && model.duration > 0) {
                (argument as? Number)?.toDouble()?.takeIf { it.isFinite() }?.let {
                    model.seek((it / model.duration).coerceIn(0.0, 1.0).toFloat())
                }
            }
            "navigate" -> if ("navigation" in perms) {
                when (argument as? String) {
                    "home" -> model.navigate(Screen.HOME)
                    "search" -> model.navigate(Screen.SEARCH)
                    "library" -> model.navigate(Screen.LIBRARY)
                    "settings" -> model.navigate(Screen.SETTINGS)
                    "player" -> model.showPlayer()
                    "back" -> model.back()
                }
            }
            "panel.open" -> if ("navigation" in perms || "player.panels" in perms) {
                when (argument as? String) {
                    "queue" -> { model.loadRemotePlaybackContext(); openPanel("Queue") }
                    "quality" -> openPanel("Playback quality")
                    "settings" -> openPanel("Player settings")
                    "audio" -> openPanel("Playback settings")
                }
            }
            "search.submit" -> if ("search" in perms) {
                val query = (argument as? String)?.trim()?.take(160).orEmpty()
                if (query.isNotBlank() && model.includesYouTube) {
                    scope.launch { model.loadRemoteSearch(query, null) }
                }
            }
            "toast" -> {
                val msg = (argument as? String)?.take(140)
                if (!msg.isNullOrBlank()) model.message = msg
            }
        }
    }
}

/**
 * Multi-surface native Jetpack Compose slot host.
 * Drop into any Vesper screen, sheet, card, overlay, player chrome, or library row.
 * Zero WebView, ever.
 */
@Composable
internal fun ExtensionSurfaceSlot(
    surface: ExtensionSurface,
    model: RoomModel,
    modifier: Modifier = Modifier,
    openPanel: (String) -> Unit = {}
) {
    if (!FeatureFlags.EXTENSIONS) return
    val context = LocalContext.current.applicationContext
    LaunchedEffect(context) { UnifiedExtensionStore.initialize(context) }
    val all by UnifiedExtensionStore.items.collectAsState()
    val matching = remember(all, surface) {
        all.filter { it.enabled && surface in it.manifest.surfaces }
            .flatMap { pkg -> pkg.slots.filter { it.surface == surface }.map { pkg to it } }
            .sortedBy { it.second.order }
    }
    if (matching.isEmpty()) return

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        matching.forEach { (pkg, slot) ->
            key("${pkg.manifest.id}:${slot.id}") {
                val onAction: (String, Any?) -> Unit = { eventId, arg ->
                    val action = pkg.actions.firstOrNull { it.id == eventId }
                    if (action != null) {
                        UnifiedFeatureExecutor.execute(
                            pkg,
                            if (arg != null && action.argument == null) action.copy(argument = arg) else action,
                            model,
                            openPanel
                        )
                    }
                }
                UnifiedNodeView(slot.root, pkg, model, Modifier.fillMaxWidth(), onAction)
            }
        }
    }
}

private fun resolveTemplate(text: String, pkg: UnifiedExtensionPackage, model: RoomModel): String {
    if (!text.contains("{{")) return text
    var result = text
    if ("playback.read" in pkg.manifest.permissions) {
        val record = model.currentRecord
        val track = record?.tracks?.getOrNull(model.trackIndex)
        val q = ActiveAudioQuality.current.value
        val summary = if (q != null) "${q.codec.uppercase()} • ${q.bitrateKbps} kbps • ${(q.sampleRateHz ?: 0) / 1000} kHz" else "Standard"
        result = result
            .replace("{{playback.title}}", track?.title.orEmpty())
            .replace("{{playback.artist}}", track?.artist ?: record?.artist.orEmpty())
            .replace("{{audioQuality.summary}}", summary)
    }
    return result
}

private fun parseColorOr(hex: String?, default: Color): Color =
    hex?.takeIf { it.startsWith("#") && it.length == 7 }
        ?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
        ?: default

private fun lookupIcon(name: String?) = when (name) {
    "play" -> RecordIcons.Play
    "pause" -> RecordIcons.Pause
    "next" -> RecordIcons.Next
    "previous" -> RecordIcons.Previous
    "heart" -> RecordIcons.Heart
    "heart-filled" -> RecordIcons.HeartFilled
    "shuffle" -> RecordIcons.Shuffle
    "repeat" -> RecordIcons.Repeat
    "repeat-one" -> RecordIcons.RepeatOne
    "search" -> RecordIcons.Search
    "more" -> RecordIcons.More
    "back" -> RecordIcons.Back
    "queue" -> RecordIcons.Queue
    "lyrics" -> RecordIcons.Lyrics
    "settings" -> RecordIcons.Settings
    "audio" -> RecordIcons.Equalizer
    "music" -> RecordIcons.Note
    "download" -> RecordIcons.Download
    "sleep" -> RecordIcons.Sleep
    "library" -> RecordIcons.Library
    "home" -> RecordIcons.Home
    else -> null
}

@Composable
private fun UnifiedNodeView(
    node: UnifiedUiNode,
    pkg: UnifiedExtensionPackage,
    model: RoomModel,
    base: Modifier,
    dispatch: (String, Any?) -> Unit
) {
    var mod = base
    if (node.width > 0) mod = mod.width(node.width.dp)
    if (node.height > 0) mod = mod.height(node.height.dp)
    if (node.background == "glass") mod = mod.glass(node.radius)
    else node.background?.let {
        mod = mod.clip(RoundedCornerShape(node.radius.dp)).background(parseColorOr(it, Color.Transparent))
    }
    if (node.padding > 0) mod = mod.padding(node.padding.dp)

    val tint = parseColorOr(node.color, if (node.secondary) Muted else Ink)
    val shape = RoundedCornerShape(node.radius.dp)
    val resolvedText = resolveTemplate(node.text, pkg, model)
    val icon = lookupIcon(node.icon)

    when (node.type) {
        "column", "card" -> Column(mod, verticalArrangement = Arrangement.spacedBy(node.gap.dp)) {
            node.children.forEachIndexed { idx, child ->
                key(idx) {
                    UnifiedNodeView(child, pkg, model, Modifier.fillMaxWidth(), dispatch)
                }
            }
        }
        "row" -> Row(
            mod,
            horizontalArrangement = Arrangement.spacedBy(node.gap.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            node.children.forEachIndexed { idx, child ->
                key(idx) {
                    val childMod = when {
                        child.weight > 0f -> Modifier.weight(child.weight)
                        child.width > 0 -> Modifier.width(child.width.dp)
                        else -> Modifier
                    }
                    UnifiedNodeView(child, pkg, model, childMod, dispatch)
                }
            }
        }
        "hscroll" -> Row(
            mod.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(node.gap.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            node.children.forEachIndexed { idx, child ->
                key(idx) {
                    UnifiedNodeView(child, pkg, model, Modifier.width((if (child.width > 0) child.width else 140).dp), dispatch)
                }
            }
        }
        "box" -> Box(mod, contentAlignment = Alignment.Center) {
            node.children.forEachIndexed { idx, child ->
                key(idx) { UnifiedNodeView(child, pkg, model, Modifier, dispatch) }
            }
        }
        "text" -> Text(
            text = resolvedText,
            modifier = mod,
            color = tint,
            fontSize = node.size.sp,
            fontWeight = if (node.bold) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = if (node.maxLines > 0) node.maxLines else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
            textAlign = when (node.align) {
                "center" -> TextAlign.Center
                "end" -> TextAlign.End
                else -> TextAlign.Start
            }
        )
        "badge" -> Box(
            modifier = mod.clip(shape).padding(horizontal = 6.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(resolvedText, color = tint, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        "chip" -> Surface(
            modifier = mod.clip(shape).clickable(enabled = node.enabled && node.event != null, role = Role.Button) {
                node.event?.let { dispatch(it, node.argument) }
            },
            color = if (node.selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.08f),
            shape = shape
        ) {
            Text(
                resolvedText,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                color = tint,
                fontSize = node.size.sp,
                maxLines = 1
            )
        }
        "button" -> GlassActionButton(
            onClick = { node.event?.let { dispatch(it, node.argument) } },
            modifier = mod,
            enabled = node.enabled && node.event != null
        ) {
            Text(
                resolvedText,
                color = if (node.selected) MaterialTheme.colorScheme.primary else tint,
                fontSize = node.size.sp,
                fontWeight = if (node.bold) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2
            )
        }
        "icon_button" -> IconButton(
            onClick = { node.event?.let { dispatch(it, node.argument) } },
            modifier = mod.size(36.dp),
            enabled = node.enabled && node.event != null
        ) {
            if (icon != null) Icon(icon, contentDescription = resolvedText.ifBlank { node.icon }, tint = tint, modifier = Modifier.size(node.size.dp))
        }
        "switch" -> Switch(
            checked = node.checked,
            onCheckedChange = { checked -> node.event?.let { dispatch(it, checked) } },
            modifier = mod,
            enabled = node.enabled && node.event != null
        )
        "progress" -> LinearProgressIndicator(
            progress = { (node.value / node.max).coerceIn(0f, 1f) },
            modifier = mod.fillMaxWidth()
        )
        "slider" -> {
            var draft by remember(node.event) { mutableStateOf<Float?>(null) }
            Slider(
                value = (draft ?: node.value).coerceIn(0f, node.max),
                onValueChange = rememberHapticSliderChange(draft ?: node.value,0f..node.max){draft=it},
                valueRange = 0f..node.max,
                modifier = mod,
                enabled = node.enabled && node.event != null,
                onValueChangeFinished = {
                    draft?.let { v -> node.event?.let { dispatch(it, v) } }
                    draft = null
                }
            )
        }
        "input" -> {
            var local by remember(node.event) { mutableStateOf(node.text) }
            OutlinedTextField(
                value = local,
                onValueChange = { v -> local = v.take(160); node.event?.let { dispatch(it, local) } },
                placeholder = { Text(node.placeholder) },
                modifier = mod,
                singleLine = true,
                enabled = node.enabled && node.event != null
            )
        }
        "artwork" -> if ("playback.read" in pkg.manifest.permissions) {
            val art = model.currentRecord?.let { r -> r.tracks.getOrNull(model.trackIndex)?.let { r.forQueueTrack(it) } }
            if (art != null) Cover(art, mod.aspectRatio(1f).clip(shape), description = art.title)
        }
        "spacer" -> Spacer(mod.height((if (node.height > 0) node.height else node.gap).dp))
        "divider" -> HorizontalDivider(mod, color = Muted.copy(alpha = 0.25f))
        "lyrics" -> if ("playback.read" in pkg.manifest.permissions) {
            PlayerLyrics(model, mod.height((if (node.height > 0) node.height else 320).dp), visible = true)
        }
    }
}
