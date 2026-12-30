package vesper.core

import org.junit.Assert.*
import org.junit.Test
import vesper.sdk.ui.*

class UiValidationTest {
    @Test fun acceptsSimpleDocumentAndRegisteredEvent() {
        val child = UiNode("search", UiKind.TEXT_FIELD, events = setOf(UiEventKind.INPUT))
        val doc = UiDocument(5, UiNode("root", UiKind.COLUMN, children = listOf(child)))
        assertTrue(UiValidation.valid(doc))
        assertTrue(UiValidation.validEvent(doc, UiEvent(5, "search", UiEventKind.INPUT, text = "local audio")))
        assertFalse(UiValidation.validEvent(doc, UiEvent(4, "search", UiEventKind.INPUT, text = "stale")))
        assertFalse(UiValidation.validEvent(doc, UiEvent(5, "search", UiEventKind.CLICK)))
    }

    @Test fun rejectsDuplicateIdsTraversalAndInvalidNumericValues() {
        val duplicate = UiNode("root", UiKind.ROW,
            children = listOf(UiNode("same", UiKind.TEXT), UiNode("same", UiKind.TEXT)))
        assertFalse(UiValidation.valid(UiDocument(0, duplicate)))
        assertFalse(UiValidation.valid(UiDocument(0,
            UiNode("art", UiKind.IMAGE, image = UiImage.PackAsset("../private")))))
        assertFalse(UiValidation.valid(UiDocument(0, UiNode("slider", UiKind.SLIDER, value = Float.NaN))))
    }

    @Test fun modernUiValidatesGesturesVideoAndCanvas() {
        val node = UiNode("grid", UiKind.GRID, children = listOf(
            UiNode("first", UiKind.ICON, icon = UiIcon.PLAY),
            UiNode("second", UiKind.CANVAS, drawing = listOf(UiPrimitive(UiPrimitiveKind.LINE,
                0f, 0f, 1f, 1f, -1, 2f)))
        ), events = setOf(UiEventKind.REORDER))
        val doc = UiDocument(2, node, chrome = UiChrome.IMMERSIVE, screenKey = "player")
        assertTrue(UiValidation.valid(doc))
        assertTrue(UiValidation.validEvent(doc, UiEvent(2, "grid", UiEventKind.REORDER, from = 0, to = 1)))
        assertFalse(UiValidation.validEvent(doc, UiEvent(2, "grid", UiEventKind.REORDER, from = 0, to = 4)))
        assertFalse(UiValidation.valid(UiDocument(3, UiNode("root", UiKind.COLUMN, children = listOf(
            UiNode("one", UiKind.VIDEO_SURFACE), UiNode("two", UiKind.VIDEO_SURFACE))))))
        assertFalse(UiValidation.valid(UiDocument(3, UiNode("bad", UiKind.CANVAS,
            drawing = listOf(UiPrimitive(UiPrimitiveKind.OVAL, Float.NaN, 0f, 1f, 1f, -1))))))
        assertFalse(UiValidation.valid(UiDocument(3, UiNode("bad", UiKind.TEXT, style = UiStyle(scale = 20f)))))
        assertTrue(UiValidation.validEnvironment(UiEnvironment(360, 640, true, "en-IN", false)))
        assertFalse(UiValidation.validEnvironment(UiEnvironment(0, 640, true, "en-IN", false)))
    }
    @Test fun validatesCustomIconAndBoundedMotion() {
        val icon = UiNode("icon", UiKind.ICON, iconAsset = "assets/icons/custom.svg",
            iconTint = UiIconTint.FOREGROUND, iconAnimation = UiIconAnimation.ROCK, iconAnimationMs = 800)
        fun valid(node: UiNode) = UiValidation.valid(UiDocument(1, node))
        assertTrue(valid(icon))
        assertFalse(valid(icon.copy(icon = UiIcon.PLAY)))
        assertFalse(valid(icon.copy(iconAsset = null)))
        assertFalse(valid(icon.copy(iconAsset = "assets/icons/../bad.svg")))
        assertFalse(valid(icon.copy(iconAnimationMs = 1)))
        assertFalse(valid(icon.copy(kind = UiKind.TEXT)))
        assertFalse(valid(UiNode("root", UiKind.COLUMN,
            children = (1..25).map { icon.copy(id = "icon-$it") })))
    }
    @Test fun floatingChromeUsesGlobalIdsAndEvents() {
        val nav = UiNode("nav", UiKind.ROW, style = UiStyle(heightDp = 56), children = listOf(
            UiNode("tab", UiKind.BOX, events = setOf(UiEventKind.CLICK))))
        val doc = UiDocument(4, UiNode("root", UiKind.COLUMN), floating = UiFloatingChrome(navigation = nav))
        assertTrue(UiValidation.valid(doc))
        assertTrue(UiValidation.validEvent(doc, UiEvent(4, "tab", UiEventKind.CLICK)))
        assertFalse(UiValidation.valid(doc.copy(root = UiNode("tab", UiKind.TEXT))))
        assertFalse(UiValidation.valid(doc.copy(floating = UiFloatingChrome(navigation = nav.copy(style = UiStyle(heightDp = 300))))))
        assertFalse(UiValidation.valid(doc.copy(floating = UiFloatingChrome(miniPlayer = nav.copy(children = listOf(
            UiNode("secret", UiKind.TEXT_FIELD)))))))
    }

    @Test fun timedWordsAndVinylAreBounded() {
        val lyric = UiNode("lyric", UiKind.TEXT, text = "sample test",
            timedWords = listOf(UiTimedWord(0, 6, 0, 1000), UiTimedWord(7, 11, 1000, 2000)))
        val vinyl = UiNode("vinyl", UiKind.VINYL, style = UiStyle(widthDp = 240, heightDp = 240), value = .4f, events = setOf(UiEventKind.CHANGE))
        val doc = UiDocument(2, UiNode("root", UiKind.COLUMN, children = listOf(lyric, vinyl)))
        assertTrue(UiValidation.valid(doc))
        assertTrue(UiValidation.validEvent(doc, UiEvent(2, "vinyl", UiEventKind.CHANGE, value = .5f)))
        assertFalse(UiValidation.validEvent(doc, UiEvent(2, "vinyl", UiEventKind.CHANGE, value = 1.5f)))
        assertFalse(UiValidation.valid(UiDocument(0, lyric.copy(timedWords = listOf(UiTimedWord(0, 99, 0, 1000))))))
        assertFalse(UiValidation.valid(UiDocument(0, lyric.copy(timedWords = listOf(
            UiTimedWord(0, 6, 0, 1000), UiTimedWord(3, 7, 1000, 2000))))))
        assertFalse(UiValidation.valid(UiDocument(0, UiNode("root", UiKind.LAZY_COLUMN, children = listOf(vinyl)))))
        assertFalse(UiValidation.valid(UiDocument(0, UiNode("root", UiKind.COLUMN,
            children = listOf(vinyl, vinyl.copy(id = "another"))))))
    }
}
