package vesper.discord

import `in`.nishantapps.vesper.integration.discord.PresencePayload
import org.junit.Assert.*
import org.junit.Test

class PresencePayloadTest {
    @Test fun computesEpochMillisecondsAndSpeed() {
        val payload = PresencePayload.create("Track", "Artist", 20_000, 120_000, 2f, 1_000_000)!!
        assertEquals(990_000L, payload.startMs)
        assertEquals(1_050_000L, payload.endMs)
    }
    @Test fun unknownDurationDoesNotPublishTimer() {
        val payload = PresencePayload.create("Track", null, 0, -1, 1f, 1000)!!
        assertEquals(0L, payload.startMs)
        assertEquals(0L, payload.endMs)
        assertEquals("", payload.artist)
    }
    @Test fun blankTitleIsNotShared() {
        assertNull(PresencePayload.create(" \n ", "Artist", 0, 1000, 1f, 1000))
    }
    @Test fun sanitizesControlsAndPreservesUnicode() {
        val payload = PresencePayload.create("🎶".repeat(129), " A\nB ", 0, 1000, 1f, 1000)!!
        assertEquals("🎶".repeat(128), payload.title)
        assertEquals("A B", payload.artist)
    }
}
