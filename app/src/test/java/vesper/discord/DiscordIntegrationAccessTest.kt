package vesper.discord

import `in`.nishantapps.vesper.integration.discord.DiscordAccountStatus
import `in`.nishantapps.vesper.integration.discord.DiscordEntryAction
import `in`.nishantapps.vesper.integration.discord.discordEntryAction
import `in`.nishantapps.vesper.integration.discord.discordNativeAccountStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DiscordIntegrationAccessTest {
    @Test fun disconnectedOrFailedStartsOAuth() {
        for (status in listOf(DiscordAccountStatus.DISCONNECTED, DiscordAccountStatus.ERROR)) {
            assertEquals(DiscordEntryAction.AUTHORIZE, discordEntryAction(true, status))
            assertEquals(DiscordEntryAction.OFFLINE, discordEntryAction(false, status))
        }
    }

    @Test fun inFlightAuthorizationWaitsRatherThanStartingAgain() {
        for (status in listOf(DiscordAccountStatus.AUTHORIZING, DiscordAccountStatus.CONNECTING)) {
            assertEquals(DiscordEntryAction.WAIT, discordEntryAction(true, status))
        }
    }

    @Test fun onlyConnectedAccountOpensDetails() {
        for (status in DiscordAccountStatus.entries) {
            val expected = status == DiscordAccountStatus.CONNECTED
            assertEquals(expected, discordEntryAction(true, status) == DiscordEntryAction.OPEN_DETAILS)
            assertEquals(expected, discordEntryAction(false, status) == DiscordEntryAction.OPEN_DETAILS)
        }
    }

    @Test fun nativeStatesUseTheSameGate() {
        assertEquals(DiscordAccountStatus.CONNECTED, discordNativeAccountStatus(3))
        assertEquals(DiscordEntryAction.WAIT, discordEntryAction(true, discordNativeAccountStatus(1)))
        assertEquals(DiscordEntryAction.AUTHORIZE, discordEntryAction(true, discordNativeAccountStatus(5)))
    }
}
