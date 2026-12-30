# Vesper SDK 2

The Android app is the host. It owns the media session, account, providers, artwork, storage and permissions. The public JVM API lives in `:vesper-sdk`. Session policy and command validation live in `app/src/main/java/vesper/core/`, within the Android host module. The public SDK remains a separate JVM artifact with no Android, Media3, Compose or UI pack dependency. The Core policy sources retain their platform-neutral Kotlin packages.

| Component | Responsibility |
| --- | --- |
| vesper-sdk | VesperSdk, PlayerApi, QueueApi, MediaApi, ReactivePack, immutable snapshots, commands and typed replies |
| app/src/main/java/vesper/core | SessionHost, PlaybackPort, MediaPort, revocable access, validation and pagination |
| app/core/state/PlaybackSdkAdapter | Map RoomModel and Media3 operations to PlaybackPort on the main dispatcher |
| app/vesper/sdk/VesperSdkHost | Preserve existing Home extension callbacks while routing playback commands through a scoped session |

## Host lifecycle

A trusted host opens a session with explicitly granted capabilities. An empty set grants nothing. Only the host retains the session handle and calls close on disposal. RoomModel closes all remaining sessions in onCleared. A session cannot add permissions. Changing permissions requires replacing the session.

```kotlin
val session = model.openSdkSession(setOf(Capability.PLAYER_READ, Capability.QUEUE_READ))
try {
    val sdk = session.api
    val page = sdk.queue.page(limit = 25)
    if (page is Reply.Value) {
        val currentIndex = page.data.current
        // The index belongs to this revision only.
    }
} finally {
    session.close()
}
```

| Operation | Required grant |
| --- | --- |
| Playback metadata and progress flows | PLAYER_READ |
| Transport and seek in milliseconds | PLAYER_CONTROL |
| Queue revision flow and pages of 1–50 items | QUEUE_READ |
| Start a queue occurrence | QUEUE_READ and PLAYER_CONTROL |
| Move, remove, clear upcoming | QUEUE_READ and QUEUE_EDIT |

Queue positions are absolute, zero-based indexes within a revision. The same song can occur twice. Pass the first page's revision when continuing a read or issuing a command. On STALE_QUEUE discard indexes and refresh. Invalid edits to the current or historical portion are rejected. Commands execute on a serial dispatcher. Success means dispatch was accepted, not that remote playback started. Collect playback state to observe changes.

## Media sessions

The host exposes MediaApi through sdk.media. Read sdk.version before using version 2 features. An accepted command indicates dispatch. Observe the corresponding flow to see results.

| Read or action | Required grants |
| --- | --- |
| nowPlaying StateFlow | PLAYER_READ |
| Discover and mixes from the loaded home cache | DISCOVERY_READ |
| Recent, liked, native playlists, device library and local search | LIBRARY_READ |
| Online song search | SEARCH_ONLINE |
| Downloaded items and queue counts | DOWNLOAD_READ |
| Play a resolved item | A token from a read plus PLAYER_CONTROL |
| Create a playlist or add a song | LIBRARY_EDIT and tokens for additions |
| Like or unlike | LIBRARY_EDIT and DOWNLOAD_CONTROL because likes can trigger automatic downloads |
| Pause or resume all downloads | DOWNLOAD_CONTROL |
| Lyrics snapshot and lookup | LYRICS_READ |
| Video state and toggle | VIDEO_READ and VIDEO_CONTROL respectively |
| Connected, disconnected or busy | ACCOUNT_STATUS |
| Wi-Fi preference and change | SETTINGS_READ and SETTINGS_EDIT respectively |

A session keeps at most 256 selection tokens. Tokens expire on account revision changes and are scoped to that session. Browse up to 50 records per page. Search takes 1–200 characters and returns up to 40 songs. Credentials and login stay in the host.

~~~kotlin
val session = model.openSdkSession(setOf(Capability.LIBRARY_READ, Capability.PLAYER_CONTROL))
try {
    val media = session.api.media
    val results = media.search("example", online = false)
    if (results is Reply.Value) {
        results.data.firstOrNull()?.let { media.send(Action.Play(it.token)) }
    }
} finally {
    session.close()
}
~~~

## Pack boundary

The session object is for trusted host code only. The isolated worker receives a projection of playing, track presence, buffering and readiness through Messenger. Orbit can opt into the active download count with user approval in the picker. Grants are keyed by archive digest. Changing a grant closes the active session. The host renders controls and handles user gestures. The worker cannot invoke general MediaApi methods or receive account data. The standalone Original app uses the public SDK service and its own renderer; it never receives RoomModel. Full public SDK parity and third-party installation remain unfinished.

See [the starter guide](../ui-packs/README.md) for the isolated pack interface.

## Build and test

```sh
./gradlew :vesper-sdk:build :app:testDebugUnitTest --tests 'vesper.core.*'
./gradlew :app:assembleDebug
```

The public SDK JAR and sources JAR are in vesper-sdk/build/libs. Core implementation classes are compiled into the Android app; its former JVM tests now run as local Android unit tests. They use in-memory ports without a device, account, media or network access.
