package vesper.discord

import `in`.nishantapps.vesper.integration.discord.PresencePayload
import `in`.nishantapps.vesper.integration.discord.publicDiscordArtwork
import `in`.nishantapps.vesper.integration.discord.safeDiscordAvatar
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
    @Test fun visibilityOptionsRemoveHiddenFields() {
        val payload=PresencePayload.create("Track","Artist",20_000,120_000,1f,1_000_000)!!
        val hidden=payload.withOptions(false,false,null)
        assertEquals("Track",hidden.title); assertEquals("",hidden.artist)
        assertEquals(0L,hidden.startMs); assertEquals(0L,hidden.endMs); assertEquals("",hidden.artwork)
        val full=payload.withOptions(true,true,"https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg")
        assertEquals(payload.artist,full.artist); assertEquals(payload.startMs,full.startMs)
        assertTrue(full.artwork.isNotEmpty())
    }
    @Test fun artworkAllowsOnlyPublicProviderThumbnails() {
        val id="yt-track-abcdefghijk"
        val art="https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg"
        assertEquals(art,publicDiscordArtwork(id,art))
        val cover="https://lh3.googleusercontent.com/abcdefghijklm=w544-h544-l90-rj"
        assertEquals(cover,publicDiscordArtwork(id,cover))
        listOf("file:///sdcard/private.png","content://audio/123","http://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg",
            "$art?token=private","$art#private","https://i.ytimg.com.evil.com/vi/abcdefghijk/hqdefault.jpg",
            "https://user@i.ytimg.com/vi/abcdefghijk/hqdefault.jpg","https://lh3.googleusercontent.com/private/path")
            .forEach { assertNull(publicDiscordArtwork(id,it)) }
        assertNull(publicDiscordArtwork("local-track",art))
    }
    @Test fun avatarOnlyUsesDiscordCdnAndFixedSize() {
        assertEquals("https://cdn.discordapp.com/embed/avatars/2.png?size=128",safeDiscordAvatar("https://cdn.discordapp.com/embed/avatars/2.png"))
        assertNull(safeDiscordAvatar("https://cdn.discordapp.com.evil.com/embed/avatars/2.png"))
        assertNull(safeDiscordAvatar("https://cdn.discordapp.com/attachments/private.png"))
        assertNull(safeDiscordAvatar("file:///private/avatar.png"))
    }
}
