# Kotlin UI pack lab

This Android 11+ prototype uses the standard debug manifest. The lab runs alongside Vesper with independent storage and playback. Do not combine the lab build with Cast, Discord or cache-check manifest overrides.

```sh
./gradlew -PvesperUiLab=true :app:assembleDebug
./scripts/test-ui-lab.sh
```

The script installs the lab and requests Orbit and Paper in separate cold starts. It checks that each pack reaches a Compose draw after the worker verifies its isolated UID and denied INTERNET permission. First downloads require GitHub access. The DUMP-protected lab screen is for adb testing. To open it without preselecting a pack, use

```sh
adb shell am start -n in.nishantapps.vesper.uilab/in.nishantapps.vesper.sandbox.UiLab
```

Tap Orbit or Paper to download or switch. A fresh lab starts with the picker only. Verified archives live in private app storage and the last accepted choice is remembered. To exercise playback open the lab package's MainActivity, start a track and return to UiLab without force-stopping the lab. The existing production player is unchanged.

## Pack ABI 1

See ui-packs/Orbit.kt, ui-packs/Paper.kt and PackApi.kt. Each pack implements vesper.pack.PlayerPack in vesper.plugin.Entry. Its layout function receives playing and hasTrack flags and returns colours, alignment, title size and an ordered list of supported rows. The bars are decorative. Song names, the Media3 controller, timeline and transport actions stay in the host. On API 37 the isolated process could not create a WindowManager context. The host therefore renders Compose and does not expose arbitrary Android views to the worker.

Run scripts/build-ui-packs.sh after populating the Gradle cache. It expects JDK 21, Kotlin 2.4.20, SDK platform 37.0, build tools 36.0.0 and Python 3. D8 compiles only the plugin implementation. The ZIP contains one classes.dex. To publish a new lab fixture, commit the reviewed archives first, then pin that immutable revision and both SHA-256 digests in PackStore.kt. The APK must be rebuilt to change the allowlist.

## Security limits

Both processes verify the full archive against a built-in digest before opening it. Downloads are size-limited, use fixed HTTPS URLs without redirects, and are cached only after verification. Only the isolated service instantiates DEX, using an in-memory class loader. No login, arbitrary URLs, external actions or input widgets are part of the layout API.

This lab trusts exactly two reviewed binaries. It is not a community sandbox or a Play distribution design. Do not accept arbitrary URLs, hashes or code from users. Hostile plugins would require separate review of Binder deserialization, denial of service, deceptive UI, indirect communication, lifecycle and revocation. The runtime permission check is not an exhaustive network isolation test.
