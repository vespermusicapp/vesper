package `in`.nishantapps.vesper.ui.home

import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import kotlin.math.min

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
