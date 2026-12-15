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
