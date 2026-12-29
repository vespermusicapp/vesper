# Isolated Compose UI lab

This Android 11+ experiment keeps the existing Vesper player installed. Only the standard debug manifest declares the lab. Use the opt-in package suffix to keep your normal account and library separate. Do not combine with Cast, Discord or cache-check manifest overrides.

```sh
./gradlew -PvesperUiLab=true :app:assembleDebug
./scripts/test-ui-lab.sh
```

The script installs the lab package and launches a shell-only diagnostic activity. Its host binds to an unexported isolated service, which verifies its UID isolation and denied INTERNET permission before returning a bounded display model. The first-draw check is a rendering smoke test. It does not prove that a frame was presented or that a hostile plugin could never send data indirectly.

To test controls, open the lab package's main activity, start a track, then launch the preview again without reinstalling.

```sh
adb shell am start -n in.nishantapps.vesper.uilab/in.nishantapps.vesper.MainActivity
# After starting playback
adb shell am start -n in.nishantapps.vesper.uilab/in.nishantapps.vesper.sandbox.UiLab
```

Check title and artist updates, tap Pause and Play, rotate, and leave the activity. Verify that playback survives closing the preview.

## Trust boundary

The fixture is compiled into the debug APK. There is no downloaded code loader. The Media3 controller stays in the host. The sample receives title, artist and playing state, and returns a headline, subtitle and accent. The host owns the Compose view and play/pause action while its window has focus. It receives no credentials, file descriptors for music, or network proxy.

Do not load untrusted code into this prototype. Messenger and Bundle messages assume a cooperative peer. A production bridge would need caller-bound sessions, bounded typed messages, revocation, rate limits and protections against deceptive UI. Keep authorization outside plugin surfaces. On a OnePlus running API 37 the isolated worker could not create a window context because WindowManager was unavailable. This version deliberately keeps all window and Compose operations in the host. It does not support arbitrary Compose plugin layouts.
