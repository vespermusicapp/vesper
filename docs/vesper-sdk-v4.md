# Vesper SDK v4 (development)

The `vesper-sdk` JVM module contains only public contracts. Android models, Android context,
Media3, account sessions, raw media URLs, and filesystem paths belong in the host.
This development revision has public API version 4 and declarative UI ABI 4.
The shipped, legacy PlayerPack ABI 3/4 is separate.

## Modules

- `vesper.sdk.VesperSdk`: player, queue, catalog, library, downloads, lyrics, video, settings,
  account status and trusted host-surface requests.
- `vesper.sdk.SdkCall` / `SdkWatch`: typed requests and subscriptions.
- `vesper.sdk.TransportSdk`: extension-side implementation using an injected transport.
- `vesper.core.SessionHost` / `SdkEndpoint`: host-side dispatch, grant checks, queue revisions,
  bounded arguments and session revocation.
- Android `PlaybackSdkAdapter` / `MediaSdkAdapter`: map existing model and engine functions.
- `vesper.sdk.ui.UiExtension` / `UiValidation`: new screen/event contract and initial validation.
  The initial native renderer and bounded Messenger transport are now implemented in source.

## Independent build artifact

The SDK has a Maven publication configured under the development coordinate
`in.nishantapps.vesper:vesper-sdk:0.4.0-SNAPSHOT`. After compilation is authorized:

```sh
./gradlew :vesper-sdk:publishToMavenLocal
```

An independent extension can then use:

```kotlin
repositories {
    mavenLocal()
    mavenCentral()
}
dependencies {
    implementation("in.nishantapps.vesper:vesper-sdk:0.4.0-SNAPSHOT")
}
```

The development coordinate is published locally by the build helper. The independent public [SDK repository](https://github.com/vespermusicapp/vesper-sdk) also declares a JitPack build for `com.github.vespermusicapp:vesper-sdk:v0.4.0-alpha.1`. The custom Maven group requires DNS mapping; see the SDK README. The alpha tag is source-only until a JitPack build succeeds.

## Example: catalog and playback

```kotlin
suspend fun openAlbum(sdk: VesperSdk, query: String): Reply<CollectionPage> {
    val results = sdk.catalog.searchPage(query, MediaKind.ALBUM, online = true)
    val first = (results as? Reply.Value)?.data?.items?.firstOrNull()
        ?: return Reply.Error(Failure.REJECTED)
    return sdk.catalog.collection(first.token)
}
```

All commands use the same session's API. Tokens identify selections returned by Core, not raw
provider IDs; an extension cannot supply a custom stream, URL, content URI or filesystem path.
Search continuation tokens are bound to their original query, category and mode.
A playlist edit uses its returned revision; stale revisions are rejected.
Artwork is Core-loaded and re-encoded as bounded JPEG bytes (up to 512 x 512 / 256 KiB).
Prefer requesting images only for visible rows.

`Reply.Value(Unit)` for asynchronous backend operations means the request was accepted/started,
not that the download, stream change, login or other operation has finished. Observe state
afterwards. Read and edit grants are separate. Tokens may expire; query again.
Sensitive system surfaces (accounts, casting and document pickers) are shown by Core, never
by a pack receiving credentials or a raw platform object.

## Development status

- Media API v3 and Android adapters: implemented; Android host verification is separate from JVM tests.
- Playback state, transport, queue, audio format, EQ, crossfade, settings: implemented in source.
- Catalog, artwork, playlist, downloads, lyrics and video status: implemented in source.
- Host surface callback and SDK-side proxy: implemented in source.
- Tests for grants, validation, session closure, dispatcher and UI validation: available via :app:testDebugUnitTest --tests 'vesper.core.*'.
- UI ABI 5 (modern document UI): layouts, lazy lists/grids, text, artwork, bundled image/font assets, 32 built-in icons and custom SVG icons with tinting and bounded
  native icon motion, bounded canvas primitives, inputs, buttons, sliders, checkboxes, separators, native sheets
  and dialogs, glass tint, gradients, transforms, bounded entry/target animation, gestures,
  drag-to-reorder visible items, refresh, focus, environment changes, and immersive content.
  The video surface is owned by Core and uses the existing native texture player.
  A trusted pack picker route remains outside extension control.
- Wire v4 / Messenger transport: codecs for all 17 calls and 23 watches, typed replies,
  environments, documents and events; host-side dispatch and worker-side proxy are wired
  into the existing isolated service. No generic object deserialization.
- The new ABI uses a separate explicit digest-pinned registry (`sdkUiPacks`). The debug Original and Material packs can be pinned locally using the build helper. Legacy Orbit/Paper continue on their isolated player-pack protocol.
  The independent `ui-packs/starter/sdk` example is source-only; no pack binary/digest exists.
- The independent Original SDK source port now lives in the Original repository submodule,
  at ui-packs/original/sdk on its local feature/sdk-ui-port branch. It implements the main
  navigation, discovery, search, library, collection, player, queue, timed lyrics, download
  management and playback settings using only SDK APIs. See its README for the exact
  coverage and unmigrated features. Build and install the development archive with scripts/prepare-ui-pack-debug.sh. Release review and distribution remain separate.
  Full visual and feature parity still requires remaining screen/API work and device verification.
  ABI 5 uses SDK-rendered glass refraction for detached navigation/mini-player on supported devices; reorder is visible-items
  only, and the canvas supports lines, rectangles and ovals, not arbitrary paths or shader code.
  System/notification navigation uses the host event; extensions own screen keys and state.
  Pack storage is an opt-in, digest-scoped preference store, not filesystem or credentials access.
- Original is still the trusted debug-only implementation; no visual migration in this change.
- Remaining higher-level APIs for assistant integrations, backup/export, playlist provider sync,
  device-specific EQ profiles, advanced insights, app-update management, custom UI storage and
  extension distribution are not represented as complete public APIs. They need explicit permission
  and host interaction design, not direct imports of Core classes.

Do not accept arbitrary executable packs or relax the official digest allowlist based on this
development SDK. A public interface, typed protocol or tree validator alone is not a sandbox.


## Wire v4 runtime (source-only)

The worker receives only the SDK version, wire version, initial capability names and a bounded
environment. Core checks Messenger sender UID against the isolated worker established by the
probe, and sends only to that connection. Wire messages use fixed operation identifiers and
generated Kotlin serialization JSON codecs; no arbitrary type lookup or host code deserialization.
Every decoded call/watch still passes through `SdkEndpoint` and the existing permission checks.

- Request payload: at most 16 KiB; reply: at most 384 KiB; document: at most 240 KiB.
- Reject malformed UTF-8, excess nesting, unknown fields or mismatched call/watch operation IDs.
- At most 8 concurrent calls, 32 subscriptions, 160 inbound protocol messages per second.
- A single outstanding acknowledged reply across the host channel limits Binder backpressure;
  subscriptions conflate state and wait at least 250 ms between updates.
- Call timeout is 20 seconds plus reply transport; reply/document ack timeout is 10 seconds.
- UI update sequence/revision, validator and initial renderer profile are checked on the host,
  with local event validation on both sides. Close or failed connection revokes the session.
- A payload that exceeds its wire budget returns REJECTED rather than truncating structured data.
  Large home/lyrics snapshots may therefore require future pagination or chunking.

These controls are implementation intent, not proof of a production security boundary. No build,
emulator/device test or malicious-pack exercise has been run for this change. Only previously
reviewed digest-pinned packs remain installable. Keep the isolated Android process declaration
and deny network permission there. Do not install arbitrary DEX or broaden grants as a workaround.

The starter's build project is independent of Android/Core and now defines a `packUi` task.
Build and D8 package it only after compilation is authorized, review the resulting archive, then
register its digest and new ABI in Core. Do not pin a hypothetical digest. Original remains on the existing trusted debug path.


## UI ABI 4 and pack resource contract

`UiExtension.environmentChanged` delivers configuration changes (viewport, safe insets, language,
font scale, motion policy). `hostEvent(OPEN_PLAYER)` provides host notification/widget navigation.
`UiDocument.screenKey` remounts screen-local composition; stable node IDs preserve local state.
`UiChrome.IMMERSIVE` lets Core manage system bars while preserving its trusted exit control.
One modal and one non-lazy, non-overlay video surface are supported per document. Video read
permission is required for the texture, and video-control permission for playback mode changes.
The texture does not expose a player, stream URL, surface object or platform context to the pack.

The modern archive is up to 4 MiB compressed, contains one `classes.dex` first (up to 4 MiB), then
optional `assets/images/name.png|jpg|jpeg|webp`, `assets/fonts/name.ttf|otf` and
`assets/icons/name.svg`. Only exact names are referenced in the document. There are no directory
entries, nested archives, JS, native libraries or other executable assets. The total decompression budget is 12 MiB; at most
96 entries besides DEX, each up to 2 MiB. Core additionally bounds decoded images to 1024 pixels
per dimension, 8 million aggregate pixels, 64 image resources and 16 font resources. Temporary
font names are generated by Core. The worker receives only a read-only descriptor of the
approved archive, rechecks its full hash, and closes it before loading DEX. Legacy packs keep
the old 512 KiB, dex-only archive rule.

### Custom icons
A UI pack can provide its own vector art without bringing in Android or Compose dependencies.
Place a static SVG in the pack's assets/icons directory and reference it from an ICON node.
For example:

```kotlin
UiNode("customize-icon", UiKind.ICON,
    iconAsset = "assets/icons/customize.svg",
    iconTint = UiIconTint.FOREGROUND,
    iconAnimation = UiIconAnimation.PULSE,
    iconAnimationMs = 1200,
    description = "Customize",
    style = UiStyle(widthDp = 24, heightDp = 24))
```

Use icon (a built-in UiIcon) OR iconAsset, never both. ORIGINAL preserves SVG colors and
resolves currentColor to the node foreground; FOREGROUND tints painted shapes to the node
foreground while preserving paint transparency. Icon size uses UiStyle. SPIN, PULSE and ROCK
are trusted native animations with periods/leg durations of 200–5000 ms; NONE is the default.
They also work with built-in icons. At most 24 animated icons per document are allowed;
disabled icons and reduced-motion environments do not animate.

Supported SVG subset: viewBox (or intrinsic width/height), path, line, circle, ellipse, rect
(including rounded corners), polygon, polyline and groups; fill/stroke with solid colors,
currentColor or none, basic opacity, fill rules, stroke caps/joins and affine transforms.
Shapes are parsed once and rendered on a native canvas, preserving aspect ratio. Group opacity
is applied per shape, not offscreen group compositing. No arbitrary SVG execution: CSS,
scripts, SMIL, external links, remote resources, embedded images, text, gradients, filters,
masks, DTDs/entities, comments and unsupported elements/attributes are rejected. Export
complex artwork as a local PNG/WebP instead. SVG icons are at most 96 KiB each, 64 per pack,
64 shapes / 1024 path commands per icon, 512 shapes / 8192 commands per pack, with bounded
viewport, nesting, coordinates and geometry. Missing or malformed assets fail closed.
The starter includes an original sample icon. No network or additional SDK permission is needed
to draw these local assets; the pack must still be reviewed and digest-approved.

Storage calls require separate PACK_STORAGE_READ / PACK_STORAGE_WRITE grants. Core chooses a
private namespace by the exact installed SHA-256 digest; an update gets a new namespace by
design. Up to 64 keys (1–64 characters), 4 KiB UTF-8 per value, and 32 KiB total UTF-8 keys +
values. Accepted writes use Android private preferences and are not a synchronous disk
durability guarantee. Uninstall clears the current digest's preferences. No arbitrary path,
account cookie, player state file, database access or network API is provided. No storage
contains secrets by default; extension code should not store credentials in these preferences.

The modern pack capability registry is keyed by reviewed digest rather than pack name and is
still empty. The sensitive permission consent UX for arbitrary community packs is not complete.
Do not treat this renderer, schema, digest pinning or static source audit as proof of a
production sandbox. Remaining validation includes compiling the serialization plugin and
Android Compose code, real Binder descriptor transfer, malicious input and lifecycle tests,
video handoff, memory/performance, accessibility, reduced motion and all interaction paths.

## ABI 4: Original visual effects and trusted native surfaces

The Original SDK edition in the separate original repository can use:

- UiDocument.backdrop=ARTWORK_FLUID: Core uses its existing InkFluidBackground/AppBackground,
  prepared artwork pigments and the user's background/motion settings. The pack needs PLAYER_READ
  and ARTWORK_READ. No native record, URL, shader, texture or framebuffer enters the pack.
- UiFloatingChrome: exactly one optional navigation capsule (40–80 dp) and mini-player (44–172 dp)
  rendered as host-composited siblings above the feed. The renderer measures their on-screen
  bounds and uses the original masked glass shader on API 33+ when full refraction is enabled.
  Below API 33 or with refraction disabled, the existing tinted glass treatment remains.
  The pack must provide scroll clearance for floating controls; IDs remain globally unique.
- UiColorRole.ACCENT / ON_ACCENT / SURFACE resolve through the trusted host palette.
  Pack-provided fonts remain supported; default APP typography uses the user's existing app font.
- UiKind.VINYL: the real native Original vinyl face, one non-lazy/non-modal surface at most,
  explicit width and height 96–600 dp, normalized 0–1 position and CHANGE commit.
  PLAYER_READ + ARTWORK_READ required; PLAYER_CONTROL required for interactive seek.
- UiTimedWord: bounded, non-overlapping UTF-16 ranges in existing TEXT content,
  128 spans per node and 512 per document, using the authorized lyrics clock. LYRICS_READ required.
  Foreground/highlight roles, word color progression and bounded inactive lyric blur.
- UiPresentation: safe visual preferences delivered with the existing environment message
  (player and mini-player layout, lyric font/size/alignment/highlight/blur/translations,
  background and extension availability). No account information is included.
- Enter-only fade/slide screen transitions; reduced system motion disables animations.
  No custom shader code or screenshots are accepted from the isolated worker.

HostSurface advanced options are explicit enums: BACKGROUND, FONTS, LANGUAGE, PLAYER_LAYOUT,
MINI_PLAYER_LAYOUT, LYRICS_APPEARANCE, INTEGRATIONS (Discord), MCP (authorized clients), INSIGHTS,
BACKUP, UPDATES, CHANGELOG, FEEDBACK, EXTENSIONS (feature-flag gated), DEVICE_MUSIC, SHARE_CURRENT,
PLAYLIST_TOOLS, EQUALIZER. Calls require both HOST_UI and HOST_ADVANCED_UI; Core asks for explicit
user confirmation before navigation. Acceptance is only acceptance of the request, not confirmation
or a result. Sensitive pages are never rendered by the extension; no credentials, raw file paths,
permissions, account state, private backup data, export URI or integration data is returned.
The active pack is temporarily hidden while Core renders those existing native screens. Playlist
files and artwork tools use Core-owned system file pickers; clip creation is the native page
and does not automatically export. Integration auth checks and build feature flags remain intact.

MediaItem.editablePlaylist/generatedMix distinguish supported native playlist edits from remote
catalog collections. Existing revision-scoped playlist actions are used for reorder/remove.
The port includes a wide side-player, saved home widget visibility and card choices,
playlist editing, local onboarding, and a subset of existing Hindi/Marathi/Spanish labels
with English fallback. These are source implementations, not validated runtime parity.
True Original shared-element transitions, exact full native screen design parity, full localization,
all custom home widget kinds and all setting-specific animation nuances remain separate work.

All changes remain uncompiled, untested on devices, and no new pack digest is approved.

The old privileged Original loader and duplicated legacy screens have been removed from the Android host. Engine settings are accessible through the advanced CORE_PREFERENCES host surface. See [modular UI architecture](modular-ui.md).

UI ABI 5 adds palette roles and modes, scalloped clipping and wavy seek tracks. The Android renderer is now SDK-owned; the wire transport remains v4. See modular-ui.md. Rebuild modern packs with the current SDK.
