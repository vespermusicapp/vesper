## Vesper Material

A second independent first-party interface now lives at `ui-packs/material/`
with application ID `app.vespermusic.material`. It uses the same public SDK
service, but has its own direct native Compose screens, artwork-derived Material
palette, expressive player, navigation and visual settings. It has no dependency
on the Original project or Core source, and no internet permission. Core's
signature/package allowlist supports both reviewed APKs with separate SDK sessions.
Its normal launcher remembers whichever standalone UI was selected from setup.

Source-only checks: `python3 scripts/check-material-ui.py`.
Device test after building: `bash scripts/install-material-debug.sh --offline`
when all dependencies are cached. This does not uninstall or clear app data.

# Standalone Original runtime

Original's recommended runtime is now the independently installable Android
project in `ui-packs/original/android/`. It has an independent Gradle wrapper,
manifest, launcher Activity, Compose renderer, icons, SVG decoder, artwork
palette, local shader and UI-specific storage. It consumes its presentation
logic in the sibling `sdk/` directory of the Original repository. Its only Vesper
build dependency is the published SDK; neither an Android app module nor
a Core implementation module is on its compile classpath.

The APK binds the signature-protected `StandaloneUiService` using
`StandaloneUiProtocol`. The service authorizes the first-party package and
matching signing identity, opens a bounded SDK session, and handles typed
requests, streams and UI visibility. It has no UI-render protocol. Core and
the standalone Activity share playback through the SDK. UI appearance and
UI-private persistence are local to Original, unlike engine settings.

Original's own launcher is usable directly; the Core selector can also open it
and persist that selection. If the standalone APK is absent, the selector
offers setup rather than loading an Original renderer. Existing archive-mode
development support is retained separately for compatibility; it is not the
standalone runtime. No production APK or SDK publication has been generated
by this extraction.

Known remaining work: standalone video-surface transport, independently
implemented login/casting/import and advanced integration workflows, device
verification and exact visual parity. Those host capabilities are not granted
to the standalone APK.

`python3 scripts/check-standalone-original.py` verifies the source boundary
without compiling either application.

---

## Core module consolidation

The host's former `:vesper-core` Gradle module is merged into `:app`. Its platform-neutral Kotlin classes keep the `vesper.core` namespace under `app/src/main/java/vesper/core/`; local JVM tests live under `app/src/test/java/vesper/core/`. The separate public `:vesper-sdk` module and independent Original Android project are unchanged. Core tests now run with `./gradlew :app:testDebugUnitTest --tests 'vesper.core.*'`. No legacy Core JAR is needed.

## Historical archive-mode extraction (retained for reference)

# Modular UI architecture

The Android app no longer hosts a privileged Original screen tree. The first-party interface lives in the vesper-original Git submodule at ui-packs/original/sdk; this independent Gradle project compiles against in.nishantapps.vesper:vesper-sdk:0.4.0-SNAPSHOT, not the Android application.

## Android host responsibilities

- sandbox/: trusted onboarding, picker, verified persistent pack storage, isolated worker, SDK document rendering, generic native effects, video surface and trusted native-page navigation.
- data/home/: shelf preferences, home section assembly and saved home cache.
- data/library/: library filters, groups and preference models.
- data/search/: search history and matching helpers.
- playback/, data/, core/state/: playback, providers, persistence and adapters.
- ui/: shared native render primitives and trusted host surfaces, including account access, settings for the engine, casting, system pickers, backup, EQ, insights and share flows. This is not the Original interface.
- vesper-sdk/: public contracts for pack developers.
- app/src/main/java/vesper/core/: validation, capability enforcement, session lifecycle and archive parsing (now within the Android host module).

The legacy ABI for Orbit and Paper remains isolated and supported. The earlier privileged Original archive in the submodule is historical and incompatible with the current host. No direct host-process loader remains.

## Local development

Run `bash scripts/install-original-sdk-debug.sh --offline` with a connected device and populated dependency cache. It compiles SDK and Core, tests the independent pack, pins the exact archive digest in the debug APK, verifies the device copy and installs without clearing application data. A new pack digest needs another build and copy. The app reads a successfully activated pack from no-backup private storage on restart and returns to the picker if verification fails.

The local-development digest pin does not authorize arbitrary packs or enable Original SDK on an ordinary release APK. A production release needs a reviewed, immutable archive and digest registration.

## Verification

`python3 scripts/check-ui-extraction.py` catches accidental restoration of the old host loader or full-screen implementations. `scripts/test-core-startup.py` requires a fresh disposable emulator and an APK built with the matching Original SDK digest. It checks activation, cold restart and recovery from corruption. Test other shared native pages and the pack before releasing after a host change.


## Settings ownership

The active pack draws normal settings through SDK nodes. Core validates and persists typed appearance and engine changes (SETTINGS_EDIT). The Original pack now owns player and mini-player layout, artwork background, glass, lyric appearance, network and data settings, parametric equalizer, and smart download controls. Pack-only preferences such as Home ordering are stored in the pack's private storage.

The existing read-only appearance environment still feeds the shared host renderer. No pack receives Android SharedPreferences or Context. Cache management and haptics, the global font catalog and language selector, account flows, permission requests, file pickers and other advanced native integrations still use trusted host pages until appropriate typed APIs are available. Host page compatibility routes remain for other allowed packs.
