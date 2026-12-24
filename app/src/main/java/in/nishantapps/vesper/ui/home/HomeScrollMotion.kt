package `in`.nishantapps.vesper.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/** A single, shared viewport for Home's vertical list and its full-width horizontal rails. */
internal data class HomeMotionViewport(
    val bounds: State<Rect?>,
    val topInset: Float,
    val bottomInset: Float
) {
    fun visibleBounds(): Rect? = bounds.value?.let {
        val top = it.top + topInset
        val bottom = it.bottom - bottomInset
        if (bottom > top && it.width > 0f) Rect(it.left, top, it.right, bottom) else null
    }
}

internal val LocalHomeMotionViewport = compositionLocalOf<HomeMotionViewport?> { null }

internal data class HomeCardMotionSample(
    val alpha: Float = 1f,
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
)

private data class EdgeMotion(val progress: Float, val direction: Float)

private fun edgeMotion(start: Float, end: Float, minEdge: Float, maxEdge: Float, distance: Float): EdgeMotion {
    val span = min(end - start, maxEdge - minEdge)
    if (span <= 0f || distance <= 0f) return EdgeMotion(1f, 0f)
    val visible = (min(end, maxEdge) - max(start, minEdge)).coerceAtLeast(0f)
    val position = (visible / min(span, distance)).coerceIn(0f, 1f)
    val eased = position * position * (3f - 2f * position)
    val leading = (minEdge - start).coerceAtLeast(0f)
    val trailing = (end - maxEdge).coerceAtLeast(0f)
    val direction = when {
        leading > trailing -> -1f
        trailing > leading -> 1f
        else -> 0f
    }
    return EdgeMotion(eased, direction)
}

/** Scroll position is the clock: reversing direction reverses motion without restarting a tween. */
internal fun homeCardMotionSample(
    card: Rect, viewport: Rect, revealX: Float, revealY: Float, travel: Float
): HomeCardMotionSample {
    if (card.width <= 0f || card.height <= 0f || viewport.width <= 0f || viewport.height <= 0f)
        return HomeCardMotionSample()
    val x = edgeMotion(card.left, card.right, viewport.left, viewport.right, revealX)
    val y = edgeMotion(card.top, card.bottom, viewport.top, viewport.bottom, revealY)
    val progress = min(x.progress, y.progress)
    return HomeCardMotionSample(
        alpha = progress,
        scale = 1f - .08f * (1f - progress),
        offsetX = x.direction * travel * (1f - x.progress),
        offsetY = y.direction * travel * (1f - y.progress)
    )
}

/**
 * Measure an untransformed outer box, then change only the child's render layer.
 * The layer reads snapshot state directly, so scrolling doesn't recompose the card.
 */
@Composable
internal fun HomeScrollCard(modifier: Modifier = Modifier, content: @Composable (Modifier) -> Unit) {
    val viewport = LocalHomeMotionViewport.current
    if (viewport == null) {
        content(modifier)
        return
    }
    val bounds = remember { mutableStateOf<Rect?>(null) }
    val density = LocalDensity.current
    val revealX = with(density) { 76.dp.toPx() }
    val revealY = with(density) { 108.dp.toPx() }
    val travel = with(density) { 12.dp.toPx() }
    Box(modifier.onGloballyPositioned { coordinates ->
        val origin = coordinates.positionInRoot()
        bounds.value = Rect(origin.x, origin.y, origin.x + coordinates.size.width, origin.y + coordinates.size.height)
    }, propagateMinConstraints = true) {
        content(Modifier.graphicsLayer {
            val card = bounds.value
            val visible = viewport.visibleBounds()
            val sample = if (card != null && visible != null)
                homeCardMotionSample(card, visible, revealX, revealY, travel)
            else HomeCardMotionSample()
            alpha = sample.alpha
            scaleX = sample.scale
            scaleY = sample.scale
            translationX = sample.offsetX
            translationY = sample.offsetY
        })
    }
}
