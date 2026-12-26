package vesper.discord

import `in`.nishantapps.vesper.integration.discord.DiscordAccountConfig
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
}
