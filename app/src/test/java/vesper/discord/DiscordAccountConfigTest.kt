package vesper.discord

import `in`.nishantapps.vesper.integration.discord.DiscordAccountConfig
import `in`.nishantapps.vesper.integration.discord.DiscordListeningStats
import org.junit.Assert.*
import org.junit.Test

class DiscordAccountConfigTest {
    @Test fun linkedRolesAreDisabled() {
        assertFalse(DiscordAccountConfig.LINKED_ROLES_ENABLED)
    }

    @Test fun redirectIsAppSpecific() {
        assertEquals("vesper-discord-${DiscordAccountConfig.CLIENT_ID}", DiscordAccountConfig.SCHEME)
        assertEquals("${DiscordAccountConfig.SCHEME}:/authorize/callback", DiscordAccountConfig.REDIRECT)
    }

    @Test fun disabledLinkedRolesAlwaysUseBasicScope() {
        assertEquals("identify",DiscordAccountConfig.oauthScope(false))
        assertEquals("identify",DiscordAccountConfig.oauthScope(true))
    }

    @Test fun metadataContainsOnlyApprovedAggregates() {
        val metadata=DiscordListeningStats(120,42,16,31).metadata()
        assertEquals(setOf("vesper_connected","minutes_30d","plays_30d","unique_tracks_30d","active_days_30d"),
            metadata.keys().asSequence().toSet())
        assertEquals("1",metadata.getString("vesper_connected"))
        assertEquals("120",metadata.getString("minutes_30d"))
        assertEquals("30",metadata.getString("active_days_30d"))
    }
}
