package `in`.nishantapps.vesper.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfficialCastHandoffTest {
    @Test fun validatedCatalogIdentifier() {
        assertEquals("aBc-123_456", youtubeVideoIdForCast("yt-track-aBc-123_456"))
    }
    @Test fun doesNotExposeRawStreamOrOtherIdentifiers() {
        listOf(null, "file://some-file", "https://example.org/audio", "yt-track-short",
            "yt-track-aBc-123_456&token=secret", "local-aBc-123_456").forEach {
            assertNull(youtubeVideoIdForCast(it))
        }
    }
}
