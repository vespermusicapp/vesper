# Vesper Extensions (experimental API v1)

Extensions are declarative modules, not executable scripts. Authors can use JavaScript or TypeScript to generate a JSON-compatible object; save the object as JSON or as a single `export default { ... };` module. TypeScript source containing annotations or arbitrary JavaScript expressions must be compiled to the declarative format first. There is no HTML, DOM, WebView, dynamic code evaluation, or unrestricted Kotlin bridge.

## Install

Settings → Extensions → Manage extensions → Import file (or Try example). Review its changes, install it disabled, then enable it. Use Move up / Move down to prioritize extension cards, Remove to uninstall, or Disable all to restore the original UI. Home patches do not overwrite personal layout preferences and are suspended during Home editing.

See [quick-links.js](../extensions/examples/quick-links.js) and the [TypeScript authoring SDK](../extensions/sdk/index.ts). The SDK's toModule function serializes a typed extension object into an importable .js file; author-side logic runs only in your build tools.

## API

Top-level fields: required `apiVersion: 1`, `id` (lowercase identifier, 3–80 characters), `name`, `version`; optional `cards` and `home`.

Cards: up to 6 per extension. Each has a unique `id`, `slot` ("home" or "library"), `title`, and up to 8 `components`. Cards appear below native shelves, with clear extension attribution. Component types:
- `{"type":"text","text":"Your text"}`
- `{"type":"divider"}`
- `{"type":"button","label":"Discover","action":"search"}` — allowed actions: home, search, library. Navigation requires a tap.

Home patch: `{"moveToTop":["recent"],"hide":["moods"]}`. Supported shelves: recent, mixes, moods, collection, device. Changes apply only to shelves already present and visible under the user's preferences; no extension can reveal a user-hidden shelf. Enabled extensions are applied in manager order; hide takes precedence.

## Security and limits

Local import only; 64 KiB maximum per file; 8 installed extensions; bounded strings, nesting, card and component counts. No access to files, network, secrets, private music data, playback commands, system settings, or arbitrary native code. No background scripts or automatic updates. The extension registry is excluded from system backups. No signature or publisher identity verification is implemented; names are self-declared. Only install files from sources you trust.

## Next phase

Sandboxed JS execution (separate isolated process, strict IPC and execution/memory limits), expanded developer SDK, richer native component tree and layout slots, dynamic state and user-controlled capabilities, custom screens, animation hooks and signed extension distribution. These are not part of v1. Do not claim arbitrary JS support until the sandbox is implemented and tested.


## API v2 — executable native extensions (experimental)

A .vext file is a ZIP containing exactly manifest.json and bundle.js. API v2
manifest fields are apiVersion (2), id, name, version, screens and permissions.
Supported screen names: home, search, library, player. Supported permissions:
playback.read, playback.control, library.read, library.control, search,
navigation, player.panels. Permissions and targeted screens are reviewed before
installation. Installation is disabled by default; first enabled matching
extension wins. Disable, remove or exit to the host-owned settings to restore
the original UI. Broken extensions automatically fall back to native screens.

The existing declarative v1 format is unchanged. In Settings > Extensions >
Executable extensions, import a .vext package or Try player. The built-in
example uses real React components and the existing native Vesper engine.

### Build your own package

The executable v2 SDK lives in a separate Git repository. During local
development, open the separate SDK checkout (for example, the sibling sdk directory). The old extensions/sdk/index.ts file in this Android repo
is exclusively the legacy v1 declarative authoring helper.

In the separate SDK repository:

    npm ci
    npm run check
    npm pack --pack-destination dist

The built-in player example is built from SDK examples/player/index.tsx. Copy the
resulting dist/player.vext into app/src/main/assets/extensions/native-player.vext
when refreshing the app's bundled demo. A user can import any build directly
without rebuilding Android.

The single public package is @vesper/sdk, with React at @vesper/sdk/react.
Use npx vesper init to scaffold an extension and npx vesper build to compile and
bundle it into a .vext. See the independent SDK README and PROTOCOL.md for
component documentation, examples, limits and TypeScript APIs. The framework
independent SDK and React renderer use the same v2 wire protocol.

### Runtime limits and compatibility

The AndroidX JavaScriptEngine implementation uses a separate process provided by
the system WebView package, with no view, DOM, HTML or CSS. Only the foreground
active replacement screen has a persistent JS session. Devices without required
sandbox features fall back to the stock UI. Scripts have a 512 KiB bundle limit,
32 MiB isolate heap, 2-second per-call execution limit and 64 KiB result limit;
packages are capped at 1 MiB. Rendering is periodically refreshed and UI trees
are bounded in depth and size. Timers are cooperative and foreground-only.
No arbitrary network, filesystem, remote package fetching, Node native modules,
browser APIs, native binaries, background jobs or direct Kotlin reflection.
No publisher signing or automatic updates yet. npm compatibility is limited to
packages that work with the exposed JS APIs; browser and Node-dependent
packages need adapters. The SDK is experimental, not a published stable ABI.

### Petal theme

The Petal example is implemented in the separate SDK repository using only
@vesper/sdk and @vesper/sdk/react. It replaces Home and Player and requires the
updated native renderer (horizontal shelves, keyed artwork, native icon buttons,
colors, and optional custom home header/mini-player). In Settings → Extensions,
select Try Petal theme, review permissions, install and enable. Disable other
extensions replacing Home or Player to ensure Petal owns both routes. The native
navigation bar and player exit remain available; Search, Library, and Settings
retain their stock UI.

The experimental native extension SDK v3 and example now live in the existing SDK-JS repository at `feature/native-extension-sdk-v3/native-v3/`. The old compatibility index.ts example remains in Core; the new package source is not duplicated here. The SDK-JS repository retains its existing visibility.
