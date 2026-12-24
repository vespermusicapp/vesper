package `in`.nishantapps.vesper.ui.home

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class HomeScrollMotionTest {
    private val viewport = Rect(0f, 100f, 400f, 700f)
    private fun motion(card: Rect) = homeCardMotionSample(card, viewport, 76f, 108f, 12f)

    @Test fun fullyVisibleCardIsUntransformed() {
        assertEquals(HomeCardMotionSample(), motion(Rect(20f, 150f, 180f, 350f)))
    }

    @Test fun cardRevealsSmoothlyAtBottomAndReversesAtTop() {
        val entering = motion(Rect(20f, 646f, 180f, 846f))
        val leaving = motion(Rect(20f, -46f, 180f, 154f))
        assertEquals(.5f, entering.alpha, .0001f)
        assertEquals(entering.alpha, leaving.alpha, .0001f)
        assertEquals(.96f, entering.scale, .0001f)
        assertEquals(6f, entering.offsetY, .0001f)
        assertEquals(-6f, leaving.offsetY, .0001f)
    }

    @Test fun horizontalEdgesMirrorAndDoNotShiftVertically() {
        val right = motion(Rect(362f, 200f, 522f, 400f))
        val left = motion(Rect(-122f, 200f, 38f, 400f))
        assertEquals(.5f, right.alpha, .0001f)
        assertEquals(right.alpha, left.alpha, .0001f)
        assertEquals(6f, right.offsetX, .0001f)
        assertEquals(-6f, left.offsetX, .0001f)
        assertEquals(0f, right.offsetY, .0001f)
    }

    @Test fun diagonalClippingUsesTheStrongerFade() {
        val diagonal = motion(Rect(362f, 673f, 522f, 873f))
        assertEquals(.15625f, diagonal.alpha, .0001f)
        assertTrue(diagonal.offsetX > 0f && diagonal.offsetY > 0f)
    }

    @Test fun fullyOffscreenIsInvisibleAndShortCardsCanSettle() {
        assertEquals(0f, motion(Rect(20f, 700f, 180f, 900f)).alpha, .0001f)
        assertEquals(HomeCardMotionSample(), motion(Rect(20f, 200f, 180f, 240f)))
        assertEquals(HomeCardMotionSample(), motion(Rect(-100f, -100f, 600f, 900f)))
    }

    @Test fun progressIsMonotonicAsScrollRevealsCard() {
        val samples = (0..108).map { motion(Rect(20f, 700f - it, 180f, 900f - it)) }
        assertEquals(0f, samples.first().alpha, .0001f)
        assertEquals(1f, samples.last().alpha, .0001f)
        assertTrue(samples.zipWithNext().all { (a,b) -> a.alpha <= b.alpha && a.scale <= b.scale })
    }

    @Test fun invalidViewportAndUnmeasuredCardDoNotHideContent() {
        assertEquals(HomeCardMotionSample(), motion(Rect.Zero))
        assertEquals(HomeCardMotionSample(), homeCardMotionSample(viewport, Rect.Zero, 76f, 108f, 12f))
    }
}
