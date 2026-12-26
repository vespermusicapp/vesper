# Discord account OAuth and Linked Roles (no native SDK)

**Status: temporarily disabled in Vesper.** Basic Discord account linking remains available, but the app does not request Linked Roles authorization, load or send listening statistics, or process Linked Roles verification links. Do not register the role or publish the verification page until the feature is re-enabled.

The ordinary Android build includes a public OAuth2 PKCE client for Discord account linking and optional Linked Role metadata. This is independent of the experimental Social SDK integration. Standard OAuth cannot update a user's Rich Presence; the normal build never sends RPC or Gateway presence updates.

## Developer Portal and server setup

Application ID: `1586045149371179050`.

1. Enable Public Client on the Discord application and register the exact OAuth2 redirect:
   `vesper-discord-1586045149371179050:/authorize/callback`.
2. Configure a bot user for this application. Keep the bot token on the local admin machine; never embed it in Vesper or send it in chat.
3. Host `docs/discord-linked-roles/index.html` at a public HTTPS URL. Discord requires this verification URL even when the actual user experience is in the Android app. The page only opens the normal app route; opening it does not authorize or send any statistics.
4. Preview registration with `python3 scripts/configure_discord_linked_roles.py`. When ready, set DISCORD_BOT_TOKEN securely in your local environment and run `python3 scripts/configure_discord_linked_roles.py --apply --verification-url https://YOUR-PUBLIC-HOST/discord-linked-roles/`. The script refuses to replace unrelated metadata. Alternatively set the verification URL manually in the Developer Portal.
5. Add the Vesper app/bot to your Discord server, create a non-privileged community role such as **Vesper Connected**, and select Vesper under the role's Links requirements. Require **Vesper connected = true**. Do not use self-reported device stats to grant moderation, paid access, or sensitive privileges.
6. Users open the verification page from Discord, enter Vesper, view their local 30-day totals, and explicitly choose **Authorize and share stats**. Return to the server's Linked Roles interface to request the role. The API accepting metadata does not itself assign a server role.

## Data and privacy

Basic account linking requests only `identify`. Selecting Share Stats requests `identify role_connections.write`; the app sends only the connection flag and four aggregate fields for the last 30 days: listening minutes, qualified plays, unique songs, and active days. It does not send track titles, artist names, history, email, guild membership, or audio. The exact values are shown before authorization. Updates are manual. These are client-reported stats and not trustworthy proof of app ownership.

Access credentials stay in memory; a rotated app-scoped refresh credential is encrypted in non-backed-up storage using Android Keystore. Disconnect removes local credentials; users can choose Remove Shared Role Data before disconnecting or revoke Vesper in Discord's authorized apps. Android uses an external browser, one-time state, S256 PKCE, exact redirect checking and a short-lived pending request. No bot token or client secret is shipped in the app.

## Verify

Build normal Vesper without specifying Discord SDK properties. Test ordinary OAuth, cancellation, incorrect state, offline behavior, and role metadata before/after opt-in. Test in an isolated server with a non-privileged linked role. The native SDK remains optional for live Rich Presence pending approval/licensing.

## Official references

- https://docs.discord.com/developers/topics/oauth2
- https://docs.discord.com/developers/resources/user
- https://docs.discord.com/developers/resources/application-role-connection-metadata
- https://support-dev.discord.com/hc/en-us/articles/10852186730903-How-do-I-build-an-App-with-Connection-Features
