package `in`.nishantapps.vesper.sandbox

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.fonts.GoogleFontStore
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Night
import `in`.nishantapps.vesper.ui.player.VinylSeekFace
import `in`.nishantapps.vesper.ui.player.vinylSeekFraction
import `in`.nishantapps.vesper.ui.player.vinylSeekDelta
import `in`.nishantapps.vesper.ui.theme.*
import vesper.sdk.ui.*

/** Trusted Core owns the existing artwork engine, palette, shader and active application font.
 * No RoomModel, art URI, shader source or font file enters the isolated worker. */
internal typealias SdkBackdropContent = @Composable (Modifier) -> Unit

@Composable
internal fun SdkVisualEffects(room: RoomModel, document: UiDocument, reducedMotion: Boolean,
    content: @Composable (SdkBackdropContent, Boolean) -> Unit) {
    val usesArt = document.backdrop == UiBackdrop.ARTWORK_FLUID
    val current = room.currentRecord
    val themed = if (usesArt) current?.let { record ->
        record.tracks.getOrNull(room.trackIndex)?.let { record.forQueueTrack(it) } ?: record
    } else null
    val fluid = if (usesArt) rememberPreparedFluid(themed, room.youtubeAccountRevision) else null
    val target = artworkAccent(fluid?.takeIf { it.fromArtwork }?.pigment)
    val accent by animateColorAsState(target, tween(if (reducedMotion) 0 else 1800), label = "sdk artwork palette")
    val context = LocalContext.current.applicationContext
    val font by GoogleFontStore.active.collectAsState()
    LaunchedEffect(context) { GoogleFontStore.initialize(context) }
    val typography = remember(font) { appTypography(font?.family) }
    MaterialTheme(typography = typography, colorScheme = darkColorScheme(background = Night, surface = Color(0xff251d27),
        onSurface = Ink, primary = accent, onPrimary = Night, primaryContainer = artworkTrackColor(accent),
        onPrimaryContainer = Ink, secondary = accent, tertiary = accent)) {
        CompositionLocalProvider(LocalAppFont provides font?.family) {
            content({ modifier ->
                AppBackground(themed, room.playing, room.youtubeAccountRevision, fluid, room.backgroundPreferences,
                    motionEnabled = room.motionBackground && !reducedMotion, modifier = modifier)
            }, room.backgroundPreferences.fullRefraction)
        }
    }
}

/** Native vinyl face with bounded SDK fraction. Gesture completion emits one event.
 * Reduced-motion disables the disc's rotation, and no action is sent while disabled. */
@Composable
internal fun SdkVinylView(room: RoomModel, node: UiNode, modifier: Modifier, reducedMotion: Boolean,
    onChange: (Float) -> Unit) {
    val record = room.currentRecord ?: return
    val track = record.tracks.getOrNull(room.trackIndex) ?: return
    val item = record.forQueueTrack(track)
    val enabled = node.enabled && UiEventKind.CHANGE in node.events
    val commit by rememberUpdatedState(onChange)
    val fraction = (node.value ?: 0f).coerceIn(0f, 1f)
    var draft by remember(node.id, item.id) { mutableStateOf<Float?>(null) }
    var rotation by remember(node.id, item.id) { mutableFloatStateOf(0f) }
    val latestFraction by rememberUpdatedState(fraction)
    var gestures = modifier
    if (enabled) gestures = gestures.pointerInput(node.id, item.id) {
        detectTapGestures { position ->
            commit(vinylSeekFraction(position.x, position.y, size.width.toFloat(), size.height.toFloat()))
        }
    }.pointerInput(node.id, item.id) {
        detectDragGestures(
            onDragStart = { position ->
                val next = vinylSeekFraction(position.x, position.y, size.width.toFloat(), size.height.toFloat())
                rotation += vinylSeekDelta(latestFraction, next)
                draft = next
            },
            onDragCancel = { draft = null },
            onDragEnd = { draft?.let(commit); draft = null }
        ) { change, _ ->
            val next = vinylSeekFraction(change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat())
            rotation += vinylSeekDelta(draft ?: latestFraction, next)
            draft = next
            change.consume()
        }
    }
    Box(gestures, contentAlignment = Alignment.Center) {
        VinylSeekFace(item, room.playing && !reducedMotion, draft ?: fraction, draft != null,
            rotation, { if (enabled) commit(it) }, Modifier.fillMaxSize(), enabled = enabled)
    }
}
