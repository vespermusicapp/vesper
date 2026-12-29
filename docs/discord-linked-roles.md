# Discord account OAuth and Linked Roles

**Status: disabled pending backend implementation.** Basic Discord account linking remains available and requests only `identify` through public-client OAuth2 PKCE.

Discord does not permit `role_connections.write` with PKCE, and the scope is also disallowed with implicit grants. Re-enabling Linked Roles requires a confidential server-side OAuth authorization-code exchange. Never embed a Discord client secret or bot token in the APK or a static webpage.

## Planned architecture

- Vesper calculates local 30-day aggregates and previews them to the user. Sharing must be an explicit action.
- A public verification page opens the Android app. A serverless function or small HTTPS backend handles the confidential OAuth exchange and metadata submission.
- A backend must bind the short-lived consent request to the OAuth state, protect against replay, and never accept a Discord user ID from an untrusted client as authorization.
- Manual updates and deletion should be separately consented to; avoid retaining credentials unnecessarily.
- Registered metadata: connection flag, listening minutes, qualified plays, unique songs, active days. These are device-reported and should only be used for cosmetic roles.

Do not configure the verification URL or register metadata until the backend is implemented and tested. GitHub Pages can host the static verification page but cannot keep a server-side secret or perform the confidential exchange.

## Official references

- https://docs.discord.com/developers/topics/oauth2#pkce
- https://docs.discord.com/developers/resources/application-role-connection-metadata
- https://github.com/discord/linked-roles-sample
