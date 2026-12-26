# Experimental Discord Rich Presence

## Eligibility and licensing (release blocker)

Discord documents Android local RPC without authentication in Social SDK 1.10+.
The installed Discord app must be signed in and Vesper must have its own registered
Discord application ID. This path uses no OAuth, user credentials or server.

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
Upload a static Vesper application art asset with key `vesper`.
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
or AAR before the distribution question is resolved. No client secret or
Discord access token should be supplied. Verify the merged debug manifest:
the SDK must not add voice, microphone, contacts, camera or unrelated permissions.

Open Vesper, then Settings → Discord. Enable Rich Presence only if you meet
Discord's age and account requirements and want your activity visible.
Play a track while Discord is installed and signed in. Verify the profile
displays the title, artist, logo and time where supported. Some Discord clients
may display a different activity type; confirm Listening behavior on-device.

Test: enable during playback, skip, seek, pause/resume, stop, disable while
playing, close UI with background playback, stop the service, play local music,
and test with Discord missing or signed out. Music must remain unaffected.
Activity is not shared during buffering/paused playback. SDK and Android
can affect asynchronous clearing and delivery; verify with a second account
and Discord privacy settings. No raw artwork URLs or file paths are forwarded.

Normal build/test (no SDK):
```sh
./gradlew :app:testDebugUnitTest --tests vesper.discord.PresencePayloadTest \
  --tests 'in.nishantapps.vesper.ui.settings.SettingsCategoryTest' :app:assembleDebug
```
