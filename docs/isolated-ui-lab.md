# Vesper Core and standalone UI packs

Build with JDK 21 and ./gradlew :app:assembleDebug. This experimental branch uses the regular Vesper application ID. Use a disposable emulator to avoid replacing a daily installation.

On first launch choose Original, Orbit or Paper. Download a pack or import its matching official .vesperui archive. No music interface is selected or packaged by default. Core remembers a successful choice and loads it from private storage offline. A missing, damaged or failed pack returns to the chooser. Use UI packs from Home or Library to change or remove an interface.

## Original (first-party debug extension)

Long-press the Vesper launcher icon and choose UI packs to switch or uninstall a pack. The previous glass mockup has been replaced. If the previous Original is cached, download Original again.

The 907-line RecordRoom composition from da2254ece4bca48703dc73f11642e89f1d1a6a32 lives in ui-packs/Original.kt. Its entry calls shared native screens, resources and services from Core. Core handles the launcher and pack picker. The composition owns its original navigation, player, settings, overlays and Monochrome challenge. It receives RoomModel and UpdateController directly.

Original runs with full app privileges. Only the exact compiled-in SHA-256 of the reviewed first-party module may enter this path. Never route other modules here. The module depends on internal Kotlin names and resources of a matching debug build. Release builds omit this option because R8 can rename and strip dependencies. Do not distribute this prototype as a production loader.

Run scripts/build-original.sh with JDK 21 on PATH and JAVA_HOME set. Publish the archive, update REV and ORIGINAL_SHA in PackStore.kt and rebuild Core. Keep Orbit and Paper in the same revision. Test on a clean emulator before rolling out changes.

## Isolated packs (Orbit and Paper)

Under Player, tap Customize player. Move rows up, hide the artist, timeline or action group, change the title size, alignment, cover, rotation and accent, then Save. Each pack stores its own overrides on the device. Restore pack defaults followed by Save clears them. Cancel leaves the previous values intact.

## Pack ABI 3 and reactive ABI 4

See ui-packs/Orbit.kt, ui-packs/Paper.kt and vesper-sdk/src/main/kotlin/vesper/pack/PackApi.kt. ReactivePack adds a minimum SDK check and a limited state snapshot. Orbit can receive active download counts with explicit permission. Each pack implements vesper.pack.PlayerPack in vesper.plugin.Entry. Its layout function receives playing and hasTrack flags and returns colours, alignment, title size and an ordered list of supported rows. The host validates each page and section permutation, limits collection columns to one or two, and bounds corner radii, transition durations and vinyl rotation. Orbit uses a two-column grid and rotating cover. Paper uses a list and a stationary square cover. Packs also return a player tree and a page wrapper built using the Kotlin DSL. The host owns the composables and callbacks.

### Authoring a player

```kotlin
val player = screen {
    gradient(0xFF282547.toInt(), 0xFF10121D.toInt()) {
        box(14) {
            split(at = 560) {
                artwork(size = 220, gesture = Gesture.BOTH)
                glass(radius = 24) {
                    column {
                        title(Face.USER)
                        artist(Face.MONO)
                        timeline()
                        row { previous(); play(60); next() }
                        actions()
                    }
                }
            }
        }
    }
}
val pages = screen { box(4) { content() } }
```

Use these as the player and pages fields in Layout. A screen has a single root. Home, Search, Lyrics and Library share a wrapper around one host content slot. Each player requires one of each of the eight controls above. The Kotlin function may branch on playing and hasTrack. The transport button size and background in Orbit demonstrate state changes.

- A split has two children. It uses a column below its available width threshold in dp and two equal columns above it. Rows allocate equal widths. Box is a centered, padded single-child frame.
- Glass draws a translucent gradient and rim. It does not sample or blur other windows.
- Pass x,y coordinate pairs on a 24-unit grid to previous, next or mark for a custom stroked polyline. A path may have up to 20 points. Host buttons own action labels.
- Face.USER honors the host-selected font. Other choices are SANS, SERIF and MONO. No font files are loaded from the plugin.
- Swipe the cover left or right by at least 64 dp to change tracks. Orbit also supports double-tap to like. Paper uses swipe only.
- User row reordering takes precedence and switches to a vertical layout. Restore defaults to return to the authored hierarchy.

### Validation

Run scripts/test-ui-layouts.sh with JDK 21 for Starter, Orbit and Paper and malformed input tests. Set ANDROID_SERIAL to a fresh English emulator and run python3 scripts/test-core-startup.py after building debug. This exercises offline activation, restart and recovery using a local fixture.

| Surface | Host functionality |
| --- | --- |
| Home | Recent tracks, daily mixes and paginated discovery |
| Search | Debounced song search and matching downloads or indexed device tracks |
| Library | Likes, playlists, downloads and indexed music |
| Player | Artwork, elapsed time, seeking, previous, play or pause, next, shuffle, like and repeat |
| Lyrics | Timed line highlighting and seeking, plain text fallback |

Song names, the Media3 controller, timeline and transport actions stay in the host. On API 37 the isolated process could not create a WindowManager context. The host therefore renders Compose and does not expose arbitrary Android views to the worker.

Run scripts/build-ui-packs.sh after populating the Gradle cache. It expects JDK 21, Kotlin 2.4.20, SDK platform 37.0, build tools 36.0.0 and Python 3. D8 compiles only the plugin implementation. The ZIP contains one classes.dex. To publish a new pack, commit the reviewed archives first, then pin that immutable revision and all SHA-256 digests in PackStore.kt. The APK must be rebuilt to change the allowlist.

## Security limits

For Orbit and Paper, both processes verify the full archive against a built-in digest before opening it. Downloads are size-limited, use fixed HTTPS URLs without redirects, and are cached only after verification. Only the isolated service instantiates DEX, using an in-memory class loader. No login, arbitrary URLs, external actions or input widgets are part of the layout API.

Core trusts exactly three reviewed binaries. It is not a community sandbox or a Play distribution design. Do not accept arbitrary URLs, hashes or code from users. Hostile plugins would require separate review of Binder deserialization, denial of service, deceptive UI, indirect communication, lifecycle and revocation. The runtime permission check is not an exhaustive network isolation test.

## Playback navigation

Tap a song to start playback in place. Tap the compact player above the tabs to expand it. Its controls support play or pause, next, and queue access. The full player has a Queue shortcut next to Customize player.

Search offers Songs, Albums and Playlists. Opening a collection shows its cover and track list. Tap a track to play from that index or open its overflow menu to play it next or append it. The collection also supports play, shuffle, like and enqueue. If nothing is playing, Vesper starts the first item you enqueue.

Queue uses the existing Vesper drag handles and swipe removal for upcoming tracks. Clearing the upcoming queue requires confirmation. Use Back to return to a collection or the previous tab. Each tab retains its own list position while the lab is open. Queue controls use a dark surface for compatibility with the existing light-coloured queue rows.

Navigation and media actions stay in the host. Version 3 packs need no new permissions or rebuild to use these screens.

Run the focused checks with
```sh
./gradlew :app:testDebugUnitTest --tests '*QueueOrderTest' --tests '*LabRoutesTest'
```
