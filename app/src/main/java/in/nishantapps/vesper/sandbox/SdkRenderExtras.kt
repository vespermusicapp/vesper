package `in`.nishantapps.vesper.sandbox

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.components.RecordIcons
import vesper.sdk.ui.*
import kotlin.math.abs

internal fun UiFit.contentScale() = when (this) {
    UiFit.FIT -> ContentScale.Fit
    UiFit.CROP -> ContentScale.Crop
    UiFit.FILL -> ContentScale.FillBounds
}

internal fun Modifier.sdkPadding(insets: UiInsets) =
    padding(start = insets.start.dp, top = insets.top.dp, end = insets.end.dp, bottom = insets.bottom.dp)

/** Bounded motion runs natively; no frame-by-frame IPC is needed. */
@Composable
internal fun Modifier.sdkStyle(node: UiNode, width: Int, height: Int, reducedMotion: Boolean): Modifier {
    val style = node.style
    val animating = !reducedMotion && style.motion != UiMotion.NONE
    val duration = if (animating) style.motionMs.takeIf { it > 0 } ?: 240 else 0
    val spec: FiniteAnimationSpec<Float> = if (animating && style.motion == UiMotion.SPRING)
        spring(dampingRatio = .8f, stiffness = Spring.StiffnessMediumLow) else tween(duration)
    val appearance = remember(node.id) { Animatable(if (animating) 0f else 1f) }
    LaunchedEffect(animating, style.motion, duration) {
        if (animating) appearance.animateTo(1f, spec) else appearance.snapTo(1f)
    }
    val opacity by animateFloatAsState(style.opacity, spec, label = "pack opacity")
    val scale by animateFloatAsState(style.scale, spec, label = "pack scale")
    val rotation by animateFloatAsState(style.rotation, spec, label = "pack rotation")
    val x by animateFloatAsState(style.offsetXDp.toFloat(), spec, label = "pack x")
    val y by animateFloatAsState(style.offsetYDp.toFloat(), spec, label = "pack y")
    val background by animateColorAsState(style.background?.let { Color(it) } ?: Color.Transparent,
        tween(duration), label = "pack background")
    val end by animateColorAsState(style.gradientEnd?.let { Color(it) } ?: background,
        tween(duration), label = "pack gradient")
    val corner = RoundedCornerShape(style.cornerDp.dp)
    var m = this.sdkPadding(style.margin)
    if (style.widthDp != null) m = m.width(checkNotNull(style.widthDp).dp)
    else if (style.fillWidth) m = m.fillMaxWidth()
    if (style.heightDp != null) m = m.height(checkNotNull(style.heightDp).dp)
    else if (style.fillHeight) m = m.fillMaxHeight()
    m = m.widthIn(max = width.dp).heightIn(max = height.dp)
    style.aspectRatio?.let { m = m.aspectRatio(it) }
    m = m.zIndex(style.zIndex).graphicsLayer {
        val entered = appearance.value.coerceIn(0f, 1f)
        val appearFade = if (animating && style.motion == UiMotion.FADE) entered else 1f
        val appearScale = if (animating && style.motion in setOf(UiMotion.SCALE, UiMotion.SPRING)) .9f + entered * .1f else 1f
        alpha = (opacity * appearFade).coerceIn(0f, 1f)
        scaleX = scale.coerceIn(.25f, 3f) * appearScale
        scaleY = scale.coerceIn(.25f, 3f) * appearScale
        rotationZ = rotation
        translationX = x.dp.toPx()
        translationY = y.dp.toPx() + if (animating && style.motion == UiMotion.SLIDE) (1f - entered) * 24.dp.toPx() else 0f
    }
    if (style.effect == UiEffect.SHADOW) m = m.shadow(6.dp, corner)
    if (style.cornerDp > 0) m = m.clip(corner)
    m = when (style.effect) {
        UiEffect.GRADIENT -> m.background(Brush.verticalGradient(listOf(background, end)), corner)
        UiEffect.GLASS -> {
            // Translucent, tinted, highlighted glass treatment. No screenshot or other-app pixels.
            val tint = style.glassTint?.let { Color(it) } ?: Color.White
            m.background(background, corner)
                .background(Brush.linearGradient(listOf(tint.copy(alpha = .18f), tint.copy(alpha = .045f))), corner)
                .border(1.dp, tint.copy(alpha = .23f), corner)
        }
        else -> m.background(background, corner)
    }
    style.borderColor?.let { if (style.borderDp > 0) m = m.border(style.borderDp.dp, Color(it), corner) }
    return m
}

@Composable
internal fun Modifier.sdkSwipe(node: UiNode, fire: (UiEventKind) -> Unit): Modifier {
    if (!node.enabled) return this
    val swipes = node.events.intersect(setOf(UiEventKind.SWIPE_LEFT, UiEventKind.SWIPE_RIGHT,
        UiEventKind.SWIPE_UP, UiEventKind.SWIPE_DOWN))
    if (swipes.isEmpty()) return this
    val latestFire by rememberUpdatedState(fire)
    return pointerInput(node.id, swipes) {
        var delta = Offset.Zero
        val threshold = 48.dp.toPx()
        detectDragGestures(onDragStart = { delta = Offset.Zero }, onDragEnd = {
            val kind = if (abs(delta.x) >= abs(delta.y) && abs(delta.x) >= threshold) {
                if (delta.x < 0) UiEventKind.SWIPE_LEFT else UiEventKind.SWIPE_RIGHT
            } else if (abs(delta.y) >= threshold) {
                if (delta.y < 0) UiEventKind.SWIPE_UP else UiEventKind.SWIPE_DOWN
            } else null
            if (kind != null && kind in swipes) latestFire(kind)
        }, onDragCancel = { delta = Offset.Zero }) { change, amount ->
            change.consume()
            delta += amount
        }
    }
}

/** Long-press reorder inside the visible portion of a list or grid. Commit on drop. */
@Composable
internal fun SdkReorderItem(
    parent: UiNode, child: UiNode, index: Int, reducedMotion: Boolean,
    centers: () -> List<Pair<Int, Offset>>,
    move: (Int, Int) -> Unit,
    content: @Composable (Modifier) -> Unit
) {
    if (!parent.enabled || UiEventKind.REORDER !in parent.events || !child.enabled) {
        content(Modifier)
        return
    }
    val latestCenters by rememberUpdatedState(centers)
    val latestMove by rememberUpdatedState(move)
    var dragging by remember(child.id) { mutableStateOf(false) }
    var delta by remember(child.id) { mutableStateOf(Offset.Zero) }
    val previous = stringResource(R.string.pack_move_previous)
    val next = stringResource(R.string.pack_move_next)
    val actions = buildList {
        if (index > 0) add(CustomAccessibilityAction(previous) { latestMove(index, index - 1); true })
        if (index < parent.children.lastIndex) add(CustomAccessibilityAction(next) { latestMove(index, index + 1); true })
    }
    val dragModifier = Modifier.semantics { customActions = actions }
        .zIndex(if (dragging) 12f else child.style.zIndex)
        .graphicsLayer {
            if (dragging) {
                translationX = delta.x
                translationY = delta.y
                if (!reducedMotion) { scaleX = 1.02f; scaleY = 1.02f }
            }
        }
        .pointerInput(parent.id, child.id, index) {
            var origin: Offset? = null
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    origin = latestCenters().firstOrNull { it.first == index }?.second
                    dragging = origin != null
                    delta = Offset.Zero
                },
                onDrag = { change, amount ->
                    if (dragging) {
                        change.consume()
                        delta += when (parent.kind) {
                            UiKind.LAZY_COLUMN -> Offset(0f, amount.y)
                            UiKind.LAZY_ROW -> Offset(amount.x, 0f)
                            else -> amount
                        }
                    }
                },
                onDragCancel = { dragging = false; delta = Offset.Zero; origin = null },
                onDragEnd = {
                    val target = origin?.let { start ->
                        latestCenters().minByOrNull { (_, center) -> (center - start - delta).let { it.x * it.x + it.y * it.y } }?.first
                    }
                    dragging = false; delta = Offset.Zero; origin = null
                    if (target != null && target != index) latestMove(index, target)
                }
            )
        }
    content(dragModifier)
}

@Composable
internal fun SdkCanvas(node: UiNode, modifier: Modifier) {
    Canvas(modifier.defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)) {
        node.drawing.forEach { p ->
            val from = Offset(p.x * size.width, p.y * size.height)
            val to = Offset(p.endX * size.width, p.endY * size.height)
            val dimensions = Size(to.x - from.x, to.y - from.y)
            val color = Color(p.color)
            val stroke = p.strokeDp.dp.toPx()
            when (p.kind) {
                UiPrimitiveKind.LINE -> drawLine(color, from, to, strokeWidth = stroke, cap = StrokeCap.Round)
                UiPrimitiveKind.RECT -> if (stroke > 0f) drawRect(color, from, dimensions, style = Stroke(stroke))
                    else drawRect(color, from, dimensions)
                UiPrimitiveKind.OVAL -> if (stroke > 0f) drawOval(color, from, dimensions, style = Stroke(stroke))
                    else drawOval(color, from, dimensions)
            }
        }
    }
}

private fun UiIcon.vector(): ImageVector = when (this) {
    UiIcon.HOME -> RecordIcons.Home
    UiIcon.SEARCH -> RecordIcons.Search
    UiIcon.LIBRARY -> RecordIcons.Library
    UiIcon.PLAY -> RecordIcons.Play
    UiIcon.PAUSE -> RecordIcons.Pause
    UiIcon.NEXT -> RecordIcons.Next
    UiIcon.PREVIOUS -> RecordIcons.Previous
    UiIcon.HEART -> RecordIcons.Heart
    UiIcon.HEART_FILLED -> RecordIcons.HeartFilled
    UiIcon.SHUFFLE -> RecordIcons.Shuffle
    UiIcon.REPEAT -> RecordIcons.Repeat
    UiIcon.REPEAT_ONE -> RecordIcons.RepeatOne
    UiIcon.BACK -> RecordIcons.Back
    UiIcon.CLOSE -> RecordIcons.Close
    UiIcon.DOWN -> RecordIcons.Down
    UiIcon.MORE -> RecordIcons.More
    UiIcon.QUEUE -> RecordIcons.Queue
    UiIcon.LYRICS -> RecordIcons.Lyrics
    UiIcon.DOWNLOAD -> RecordIcons.Download
    UiIcon.ADD -> RecordIcons.Add
    UiIcon.SETTINGS -> RecordIcons.Settings
    UiIcon.VIDEO -> RecordIcons.Video
    UiIcon.CAST -> RecordIcons.Cast
    UiIcon.ALBUM -> RecordIcons.Album
    UiIcon.NOTE -> RecordIcons.Note
    UiIcon.EQUALIZER -> RecordIcons.Equalizer
    UiIcon.SLEEP -> RecordIcons.Sleep
    UiIcon.SHARE -> RecordIcons.Share
    UiIcon.BOOKMARK -> RecordIcons.Bookmark
    UiIcon.DONE -> RecordIcons.Done
    UiIcon.GRID -> RecordIcons.GridView
    UiIcon.LIST -> RecordIcons.ListView
}

@Composable
internal fun SdkIcon(node: UiNode, modifier: Modifier, tint: Color,
    assets: PackVisualAssets, reducedMotion: Boolean) {
    val motion = node.iconAnimation
    val animated = if (!reducedMotion && node.enabled && motion != UiIconAnimation.NONE) {
        val transition = rememberInfiniteTransition(label = "pack icon")
        val progress by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(node.iconAnimationMs, easing = if (motion == UiIconAnimation.SPIN) LinearEasing
                    else FastOutSlowInEasing),
                repeatMode = if (motion == UiIconAnimation.SPIN) RepeatMode.Restart else RepeatMode.Reverse),
            label = "pack icon progress")
        modifier.graphicsLayer {
            rotationZ = when (motion) {
                UiIconAnimation.SPIN -> progress * 360f
                UiIconAnimation.ROCK -> -12f + progress * 24f
                else -> 0f
            }
            if (motion == UiIconAnimation.PULSE) {
                scaleX = .88f + progress * .12f
                scaleY = scaleX
            }
        }
    } else modifier
    val custom = node.iconAsset
    if (custom != null) SdkVectorIcon(assets.vectors.getValue(custom), node.description,
        animated, tint, node.iconTint)
    else Icon(checkNotNull(node.icon).vector(), node.description,
        animated.defaultMinSize(24.dp, 24.dp), tint)
}
