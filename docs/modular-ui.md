# Vesper modular UI architecture

Only Vesper Core is installed as an APK. Original and Material are independent
SDK-only Kotlin projects that build .vesperui archives. Orbit and Paper keep
their legacy archive support.

- ui-packs/original/sdk: Original screens, navigation, settings, assets and events.
- ui-packs/material: Material screens, navigation/settings and theme preferences.
- vesper-sdk: public transport-independent JVM API.
- vesper-sdk/renderer: trusted Android library, with generic document rendering,
  image and vector asset decoding, glass refraction, palette, vinyl, expressive
  shapes and slider tracks. It has no app imports.
- app: playback engine, SDK capabilities, verified pack cache, isolated worker,
  setup, Android video surface and trusted native integrations. It does not
  contain first-party pack screen implementations.

The archive contains classes.dex and bounded assets. Only the isolated worker
instantiates extension code. The worker sends validated documents via Messenger.
The SDK renderer draws them within the Core activity. This is not arbitrary
native Compose plugin execution or a separately installed UI.

Material offers artwork or system colors and system/light/dark mode, expressive
cover shape and wavy seek track. Pack-private preferences use digest-scoped
SDK storage. The generic artwork/vinyl renderer is ported from the previously
independent Original Activity; parity with the former app fluid background and
vinyl drawing still needs visual/device review.

## Local build (when ready)

    python3 scripts/check-ui-packs.py
    bash scripts/build-ui-packs.sh Original Material -- --offline
    bash scripts/prepare-ui-pack-debug.sh --offline

The first command is source-only. The second creates only archives; the third
also builds one Core APK with the exact archive digests, but never installs.
Install Core once, copy the .vesperui files to the phone and import them in
the UI pack picker. A successful selection is remembered; restart verifies
the private no-backup cache. Missing, damaged or incompatible archives recover
to the picker.

Modern UI ABI 5 requires rebuilding old ABI 4 document archives; the Kotlin
data-class constructors changed. The wire and legacy PlayerPack protocols
are unchanged. The prior alpha.1 JitPack tag does not contain ABI 5.

Debug digest pins do not authorize production downloads. Publish reviewed
archives to immutable revisions, register exact digests and rebuild Core
before adding production downloads. Do not loosen the executable allowlist.

System login, permissions, casting, video surfaces, import pickers and advanced
sensitive integrations still use trusted host routes. Normal UI and settings
belong to each pack; Core validates engine changes. This is a source migration
until Kotlin compilation and device checks have been performed.
