package `in`.nishantapps.vesper.integration.discord

/** Initial login is required; additional role authorization can stay on the already authenticated page. */
internal enum class DiscordEntryAction { OPEN_DETAILS, AUTHORIZE, WAIT, OFFLINE }

internal fun discordEntryAction(online: Boolean, status: DiscordAccountStatus): DiscordEntryAction = when {
    status == DiscordAccountStatus.CONNECTED -> DiscordEntryAction.OPEN_DETAILS
    !online -> DiscordEntryAction.OFFLINE
    status == DiscordAccountStatus.AUTHORIZING || status == DiscordAccountStatus.CONNECTING -> DiscordEntryAction.WAIT
    else -> DiscordEntryAction.AUTHORIZE
}

internal fun discordNativeAccountStatus(status: Int): DiscordAccountStatus = when (status) {
    1 -> DiscordAccountStatus.AUTHORIZING
    2 -> DiscordAccountStatus.CONNECTING
    3 -> DiscordAccountStatus.CONNECTED
    4, 5 -> DiscordAccountStatus.ERROR
    else -> DiscordAccountStatus.DISCONNECTED
}

internal fun discordAccountAllowsDetails(account: DiscordAccountState): Boolean =
    account.status == DiscordAccountStatus.CONNECTED ||
        (account.username.isNotBlank() && account.status in setOf(
            DiscordAccountStatus.AUTHORIZING, DiscordAccountStatus.CONNECTING))
