package vesper.core

import org.junit.Assert.*
import org.junit.Test
import vesper.sdk.SdkWire
import vesper.sdk.ui.*

class UiExpressiveValidationTest {
    @Test fun expressiveDocumentRoundTripsAndValidates() {
        val document = UiDocument(1, UiNode("root", UiKind.COLUMN, children = listOf(
            UiNode("cover", UiKind.ARTWORK, style = UiStyle(shape = UiShape.SCALLOPED),
                image = UiImage.MediaArtwork("test-token")),
            UiNode("seek", UiKind.SLIDER, style = UiStyle(wavyTrack = true),
                value = .5f, events = setOf(UiEventKind.CHANGE)))),
            palette = UiPalette.ARTWORK, themeMode = UiThemeMode.LIGHT)
        assertTrue(UiValidation.valid(document))
        assertEquals(document, SdkWire.decodeDocument(SdkWire.encodeDocument(document)))
        assertTrue(UiValidation.validEvent(document, UiEvent(1, "seek", UiEventKind.CHANGE, value = .75f)))
    }

    @Test fun expressiveOptionsAreLimitedToSupportedNodes() {
        assertFalse(UiValidation.valid(UiDocument(1,
            UiNode("bad", UiKind.TEXT, style = UiStyle(wavyTrack = true), text = "x"))))
        assertFalse(UiValidation.valid(UiDocument(1,
            UiNode("bad", UiKind.TEXT, style = UiStyle(shape = UiShape.SCALLOPED), text = "x"))))
    }

    @Test fun motionIsBoundToItsSupportedControls() {
        fun valid(node: UiNode) = UiValidation.valid(UiDocument(1, node))
        val seek = UiNode("seek", UiKind.SLIDER, style = UiStyle(motion = UiMotion.PLAYBACK), value = .4f)
        assertTrue(valid(seek))
        assertFalse(valid(seek.copy(max = 10f)))
        assertFalse(valid(seek.copy(kind = UiKind.TEXT)))
        val list = UiNode("lines", UiKind.LAZY_COLUMN, style = UiStyle(motion = UiMotion.FOLLOW_SELECTION))
        assertTrue(valid(list))
        assertFalse(valid(list.copy(kind = UiKind.BOX)))
        val lens = UiNode("nav", UiKind.ROW,
            style = UiStyle(motion = UiMotion.TAB_LENS, widthDp = 292, heightDp = 56),
            children = listOf(UiNode("a", UiKind.BOX), UiNode("b", UiKind.BOX)))
        assertTrue(valid(lens))
        assertFalse(valid(lens.copy(children = emptyList())))
        assertFalse(valid(lens.copy(style = lens.style.copy(scroll = true))))
    }
}
