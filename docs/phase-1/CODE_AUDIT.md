# Phase 1 code audit — 2026-12-16

Scope: current development workspace, including the eight Phase 1 implementations.
This is a targeted code review and automated verification, not proof that every
code path is defect-free. No stable installation was replaced, and no release
or remote repository change was made.

## Confirmed findings and changes

| Severity | Finding | Action |
|---|---|---|
| High | Three WebView clients lacked renderer-exit handling. Android can terminate the host process after renderer failure. | Added explicit failure handling and idempotent view disposal; failed challenge views are unmounted. Sign-in requires an explicit reload after renderer exit. Real renderer-exit tests pending. |
| Medium | Download waiting-state foreground startup could fail without stopping the service. | Report the error and stop the service. Device lifecycle verification pending. |
| Medium | Connectivity-driven download queue writes could throw into an uncaught main-thread coroutine. | Catch/report failures; preserve the queue and stop if no transfer is active. |
| Build | Release assembly in offline mode failed because compose-group-mapping:2.4.20 was not cached. | Online dependency resolution succeeded; optimized release assembly and release-vital lint passed. |
| CI | Prior lint rerun was reported as unverified. | Confirmed completion: 0 errors, 211 warnings before the audit edits. Action pins matched upstream tags. First hosted CI run and branch protection remain pending. |

## Automated verification

- 574 Android unit tests and 8 Python release-tool tests passed.
- Previous isolated device suite: 31 tests passed before these audit changes.
- Debug APK built after audit edits.
- Optimized unsigned release APK built successfully with R8, resource shrinking and release-vital lint (4,055,106 bytes). Not signed or installed.
- Initial full verification: 0 lint errors, 211 warnings. A fresh lint run is needed after audit edits.
- Git whitespace check passed.

## Remaining priorities

1. Reproduce the reported unexpected backward navigation or activity exit using lifecycle logs and a sustained playback session. Do not assume the WebView change fixes it.
2. Test release APK startup, renderer exits, background playback, audio focus and crossfade on physical devices.
3. Complete live network, cache, FLAC and data-saver acceptance checks; use permitted test sources and ordinary account authorization.
4. Verify download queue transitions under metered changes, storage pressure and foreground service timeout.
5. Exercise backup file picker, actual MediaStore permission/volume changes and large libraries.
6. Review remaining lint warnings, especially compatibility, lifecycle, accessibility and untranslated text. The majority are modernization/style notices; application-context singleton warnings require context-sensitive review rather than automatic deletion.
7. Publish a development branch, verify hosted CI, and configure required checks. Review dependency security separately before releasing.

No blanket lint suppression or signing change was made.
