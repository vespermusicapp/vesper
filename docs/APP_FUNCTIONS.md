# Android AppFunctions (experimental)

Vesper exposes a small opt-in set of on-device functions using AndroidX AppFunctions 1.0.0. The existing Media3 playback service remains the sole playback engine. The feature does not start a new player or initiate a catalog search, and cannot read the library, account, media URLs or listening history.

## Enable and test

1. Install the development build on a device supporting AppFunctions (Android 16 or newer).
2. Open Vesper, select a song, and open Settings > AI & integrations > AI playback access.
3. Enable the toggle and allow Android to index the functions. Reopen Settings if registration is not ready.
4. Inspect the platform registry:

```sh
adb shell cmd app_function list-app-functions --package in.nishantapps.vesper
```

Use the exact ID reported by the registry. For example:

```sh
adb shell "cmd app_function execute-app-function --package in.nishantapps.vesper --function 'vesper.appfunctions.BaseVesperAppFunctionService#getNowPlaying' --parameters '{}'"
```

Other function names: getQueue, resumePlayback, pausePlayback, nextTrack, previousTrack. The queue response contains at most 20 titles and artists in stored queue order, not the shuffle traversal order. Playback actions acknowledge a request rather than guarantee completion.

Disable the toggle and confirm that calls are denied, including during an indexing delay. Test empty queues, first/last songs, background playback, account changes and service shutdown. Ordinary playback is unchanged on older Android versions.

The compiler entry point intentionally uses a Kotlin package without an escaped keyword to keep generated IDs consistent. This does not change Vesper's Android application ID.

External assistant discovery is restricted to Android-authorized callers. Gemini distribution requires Google's Connected Apps Platform developer preview and testing/publication steps. A local APK alone does not make the functions available to Gemini or ChatGPT.

Official documentation: https://developer.android.com/ai/appfunctions/add-appfunctions
