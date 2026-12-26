# Experimental Discord Rich Presence

For SDK-free Discord account linking and Linked Roles in normal builds, see [Discord OAuth and Linked Roles](discord-linked-roles.md). That flow does not publish live presence.

## Eligibility and licensing (release blocker)

Discord documents Android local RPC in Social SDK 1.10+, and authenticated
account linking via OAuth2 PKCE on Android. Vesper now uses the latter for this
experimental build. Vesper must have an authorized registered application ID.
The SDK exchanges a short-lived authorization code for a scoped OAuth access
token; it never requests a Discord account password or raw session token.

Discord's SDK terms grant limited rights to integrate and distribute the SDK in
an authorized application; they do not grant an open-source redistribution or
sublicensing license for the standalone SDK. Vesper is GPL-3.0. The documentation
is game-oriented and does not establish that Vesper's non-game use is authorized.
Obtain confirmation from Discord and resolve the GPL/license compatibility for
any combined distribution before shipping this feature. No proprietary SDK
artifact is tracked here. Ordinary builds do not require the SDK; SDK-enabled
builds are intentionally debug-only for local evaluation.

References:
- https://docs.discord.com/developers/discord-social-sdk/development-guides/setting-rich-presence
- https://docs.discord.com/developers/discord-social-sdk/development-guides/account-linking-on-mobile
- https://support-dev.discord.com/hc/en-us/articles/30225844245271-Discord-Social-SDK-Terms

## Local evaluation

After obtaining approval for this use case, enable Social SDK for the Vesper
application in the Discord Developer Portal, obtain the official Android AAR
from Downloads (1.10 or newer, supported version), and keep it outside Git.
The default remains the application artwork. An optional public-thumbnail mode uses the SDK’s documented external image support.
In OAuth2, register `discord-YOUR_VESPER_APPLICATION_ID:/authorize/callback`
and enable Public Client for local evaluation only. The SDK creates the PKCE
verifier and opens Discord or an external browser. The only requested scopes
are the SDK default presence scopes (openid and sdk.social_layer_presence).
Do not request guild membership, voice or messaging access.
Install a current Android NDK with C++20 support and CMake 3.22.1. Vesper's minSdk 26 exceeds the SDK's minimum Android 7.0 (API 24).

```sh
./gradlew :app:assembleDebug \
  -PvesperDiscordSdk=/absolute/path/to/discord_partner_sdk.aar \
  -PvesperDiscordAppId=YOUR_VESPER_APPLICATION_ID
```

Alternatively, put both values in the ignored worktree-root `local.properties`
using `vesperDiscordSdk` and `vesperDiscordAppId`, then explicitly opt in:

```sh
./gradlew :app:assembleDebug -PvesperDiscordLocal=true
```

Without that flag or the command-line SDK properties, the ordinary build
does not load or include the SDK, even if local configuration exists.

Both properties are required. The build is intentionally restricted to local
debug with arm64-v8a/x86_64; check the official AAR supports both or adjust the
ABI filters to its documented distribution. Do not upload the resulting APK
or AAR before the distribution question is resolved. No client secret or manually supplied Discord token is needed. OAuth access
tokens are passed directly to the SDK in memory; the rotated application-scoped
refresh credential is encrypted with Android Keystore AES-GCM in non-backed-up
app storage. Vesper attempts restoration on app launch and retries transient
connection failures with bounded backoff. Rejected credentials require explicit
reauthorization. Disconnect deletes the saved credential and ends the local session; users
can revoke the grant from Discord Authorized Apps. Verify the merged debug manifest:
the SDK must not add voice, microphone, contacts, camera or unrelated permissions.

Open Vesper, then Settings → Account → Integrations → Discord → Connect Discord. Authorize only if
you meet Discord’s age/account requirements and applicable guardian consent
requirements. Once connected, explicitly enable Rich Presence and play a track.
The settings page reports connection and presence-delivery status separately. Verify the profile
displays the title, artist, logo and time where supported. Some Discord clients
may display a different activity type; confirm Listening behavior on-device.

Test: enable during playback, skip, seek, pause/resume, stop, disable while
playing, close UI with background playback, stop the service, play local music,
cancel OAuth, deny authorization, verify reconnect after process restart,
and test with Discord missing or signed out. Music must remain unaffected.
Activity is not shared during buffering/paused playback. SDK and Android
can affect asynchronous clearing and delivery; verify with a second account
and Discord privacy settings. Only if the user opts into album artwork, allowlisted public thumbnails from remote tracks are forwarded. Local files, arbitrary hosts, query-bearing URLs and signed/private URLs are excluded. Rejected artwork falls back to the application icon. Artist and playback progress can be hidden independently; the local preview reflects the selected options. The connected account avatar is fetched from Discord’s CDN in memory only.

Normal build/test (no SDK):
```sh
./gradlew :app:testDebugUnitTest --tests vesper.discord.PresencePayloadTest \
  --tests 'in.nishantapps.vesper.ui.settings.SettingsCategoryTest' :app:assembleDebug
```

## Android diagnostic logs

For SDK-enabled debug builds, capture only the Vesper integration tag:
```sh
adb logcat -v time -s VesperDiscord
```
Events identify SDK loading, OAuth authorization, code exchange, token update,
connection status, presence publication/clearing, and timeouts. Failed SDK
callbacks report only numeric result type, HTTP status, API error code and retry
flag; no SDK response body, callback URL, authorization code, token, verifier,
or track title/artist is logged by Vesper. The SDK's native verbose logging is
not enabled.

Media3 playback positions use milliseconds. The JNI bridge converts the
calculated wall-clock timestamps to Unix seconds for ActivityTimestamps,
omits an empty artist, and omits optional unverified artwork. Validation
errors are classified using a fixed category list without logging the SDK
message or payload.

## Provider list
The integrations page lists Discord and Last.fm with locally bundled provider
marks: Discord’s official white Clyde symbol (https://discord.com/branding),
and the Last.fm mark from Simple Icons v16 (https://simpleicons.org/; CC0
icon data, subject to trademark rules). Last.fm is shown as setup required until a
registered API application and secure authentication/session exchange are
implemented. Discord's local preview is illustrative and does not publish
an activity or imply an active connection.
