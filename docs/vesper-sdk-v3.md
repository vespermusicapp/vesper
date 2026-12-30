> Historical SDK v3 development snapshot. See [SDK v4](vesper-sdk-v4.md) for the current source contract.

# Vesper SDK v3 (development)

The `vesper-sdk` JVM module contains only public contracts. Android models, Android context,
Media3, account sessions, raw media URLs, and filesystem paths belong in the host.
This development revision has public API version 3 and a new declarative UI ABI 3.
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
`app.vespermusic:vesper-sdk:0.3.0-SNAPSHOT`. After compilation is authorized:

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
    implementation("app.vespermusic:vesper-sdk:0.3.0-SNAPSHOT")
}
```

This coordinate is not published remotely and has not been built/tested yet.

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

- Media API v3 and Android adapters: implemented in source, not compilation-tested.
- Playback state, transport, queue, audio format, EQ, crossfade, settings: implemented in source.
- Catalog, artwork, playlist, downloads, lyrics and video status: implemented in source.
- Host surface callback and SDK-side proxy: implemented in source.
- Tests for grants, validation, session closure, dispatcher and UI validation: added, not run.
- UI ABI 3: layouts, lazy lists/grids, text, artwork, bundled image/font assets, 32 built-in icons and custom SVG icons with tinting and bounded
  native icon motion, bounded canvas primitives, inputs, buttons, sliders, checkboxes, separators, native sheets
  and dialogs, glass tint, gradients, transforms, bounded entry/target animation, gestures,
  drag-to-reorder visible items, refresh, focus, environment changes, and immersive content.
  The video surface is owned by Core and uses the existing native texture player.
  A trusted pack picker route remains outside extension control.
- Wire v3 / Messenger transport: codecs for all 17 calls and 23 watches, typed replies,
  environments, documents and events; host-side dispatch and worker-side proxy are wired
  into the existing isolated service. No generic object deserialization.
- The new ABI uses a separate explicit reviewed-pack registry (`sdkUiPacks`), currently empty.
  Legacy Orbit/Paper continue on their old protocol. No new executable pack is authorized.
  The independent `ui-packs/starter/sdk` example is source-only; no pack binary/digest exists.
- The independent Original SDK source port now lives in the Original repository submodule,
  at ui-packs/original/sdk on its local feature/sdk-ui-port branch. It implements the main
  navigation, discovery, search, library, collection, player, queue, timed lyrics, download
  management and playback settings using only SDK APIs. See its README for the exact
  coverage and unmigrated features. It is not a reviewed or installable artifact yet.
  Full visual and feature parity still requires remaining screen/API work and device verification.
  The renderer implements tinted glass, not true backdrop refraction/blur; reorder is visible-items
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


## Wire v3 runtime (source-only)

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


## UI ABI 3 and pack resource contract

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
