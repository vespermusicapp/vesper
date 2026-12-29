# Playback core and SDK

The Android app is the host. It owns the media session, account, providers, artwork, storage and permissions. The public JVM API lives in `:vesper-sdk`. Session policy and command validation live in `:vesper-core`. Neither module depends on Android, Media3, Compose or a UI pack.

| Component | Responsibility |
| --- | --- |
| vesper-sdk | VesperSdk, PlayerApi, QueueApi, immutable snapshots, commands and typed replies |
| vesper-core | SessionHost, PlaybackPort, revocable access, validation and pagination |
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

The current integration is in process for trusted app code. A Kotlin interface is not an IPC security boundary. Do not pass SessionHost, RoomModel or object references to downloaded code. The isolated pack worker still receives its existing presentation flags only. A future IPC adapter must bind grants to verified callers, validate bounded requests and revoke sessions on client death. The existing Android model still owns playback and catalog operations. This first extraction covers playback and queue APIs.

## Build and test

```sh
./gradlew :vesper-sdk:build :vesper-core:build
./gradlew :app:assembleDebug
```

Compiled JARs and source JARs are under each module's build/libs directory. Tests use an in-memory playback port without any Android device, account, media or network access.
