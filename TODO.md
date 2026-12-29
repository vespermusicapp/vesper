# Vesper Roadmap & TODO

A prioritized list of planned features, integrations, audio/UI upgrades, and codebase improvements for **Vesper** (`in.nishantapps.vesper`).

---

## Current handoff (0.2.5.1)

- Pending hardware validation: Android Auto and system audio output, haptics, Discord account authorization.
- Experimental Chromecast receiver implementation lives in `app/src/castExperimental`. Ordinary builds use `app/src/castStub`. The optional dependency is excluded from release builds. Before enabling public distribution, implement the official top-level Cast button and review Google Cast SDK terms and GPL-3.0 compatibility; then test on a real receiver. Only explicitly selected device audio is supported by the experiment. Streaming sources use Android output routing or an official YouTube Music handoff.
- Kotlin/JVM and Android CI still need to run; local Python checks passed. Do not treat the receiver experiment as hardware-tested.
- Settings pages, Discord authenticated detail navigation and playback verification UI are included. Linked Roles is disabled pending a confidential OAuth backend; Discord forbids its scope with PKCE. Basic Discord account linking remains available.

## 1. External Integrations & Connected Services
- [ ] **Last.fm & ListenBrainz Scrobbling**
  - Hook into `ListeningHistory.kt` to send real-time "Now Playing" updates and completed track scrobbles.
  - Support ListenBrainz user tokens and Last.fm OAuth session keys with an offline retry queue.
- [ ] **Subsonic / Navidrome / Jellyfin Client**
  - Add OpenSubsonic API support alongside YouTube Music and local files, streaming FLAC/Opus directly into Media3 ExoPlayer.
- [x] **Discord Rich Presence (Opt-In)**
  - Broadcast live track title, artist, album art, and elapsed playback timestamps via an optional bridge in `Settings → Account`.
- [ ] **Playlist Importer (Spotify / Apple Music / M3U / CSV)**
  - Extend `PlaylistTransfer.kt` to parse public playlist links and `.m3u` / `.m3u8` / CSV files and match tracks against Vesper's catalog and local library.
- [ ] **Quick Settings Tile & Automation Intents**
  - Add an Android Quick Settings tile ("Play / Pause Vesper" or "Start Mood Mix") and broadcast intents for Tasker, MacroDroid, and Home Assistant.

---

## 2. Audio Engine & Audiophile DSP (`playback/audio/`)
- [ ] **10-Band / Parametric Equalizer + AutoEq Import**
  - Upgrade `PcmToneEngine` (`AudioDsp.kt`) from 5 bands to 10 bands (or parametric filters with configurable Q-factor).
  - Support importing AutoEq JSON/text profiles mapped to per-device SHA-256 profiles in `DeviceEqStore` (`DeviceEqualizer.kt`).
- [ ] **Sub-Bass Shelf & Stereo Crossfeed / Soundstage Width**
  - Implement pure Kotlin PCM DSP stages inside `ToneProcessor` for headphone crossfeed and tunable low-shelf bass boost without vocal distortion.
- [ ] **ReplayGain / EBU R128 Tag Reader**
  - Parse embedded `REPLAYGAIN_TRACK_GAIN` and `REPLAYGAIN_ALBUM_GAIN` tags on local FLAC/Opus files and feed them into `LoudnessLeveler.kt`.
- [ ] **Fine-Grained Speed/Pitch Presets & A-B Loop**
  - Add custom speed/pitch presets and an A-B section looper in `PlaybackOptions.kt`.
- [ ] **USB DAC Hardware Telemetry**
  - Inspect connected USB interfaces via `AudioDeviceInfo` and surface exact hardware output sample rate and bit depth in `ActiveAudioQuality.kt`.

---

## 3. Android Auto, Cast & Multi-Device (`playback/car/` & `CastOutputController.kt`)
- [ ] **Android Auto Album Artwork `ContentProvider`**
  - Replace `fallbackArt` (`ic_vesper`) in `CarLibraryCallback.kt` with a `ContentProvider` serving cached/local cover art on car head units.
- [ ] **Deeper Android Auto Browse Tree & Voice Search**
  - Add **Albums**, **Artists**, **Personal Mixes**, and **Downloads** folders to `CarLibraryCallback.kt` and improve `MEDIA_PLAY_FROM_SEARCH` query matching.
- [ ] **Upgrade `CastOutputController` to `MediaRouter2` + Live Output State**
  - Migrate from deprecated `MediaRouter` to Android 11+ `MediaRouter2` (keeping fallback) and hoist active route state so the player/mini-player reflects Bluetooth/Cast devices live.
- [ ] **DLNA / UPnP Network Renderer Casting**
  - Cast audio streams directly to local Wi-Fi speakers, receivers, and smart TVs over UPnP/DLNA without Google Play Services dependencies.

---

## 4. Lyrics, Metadata & Local Library (`data/local/` & `playback/lyrics/`)
- [ ] **In-App `.lrc` Timestamp Offset & Sync Editor**
  - Add timestamp shifting (`-0.5s` / `+0.5s` or ms fine-tune), raw LRC paste, and tap-to-sync editing saved to sidecar `.lrc` files (`OfflineLyrics.kt`).
- [ ] **Local Track Metadata & Cover Art Editor**
  - Edit title, artist, album, and embedded artwork for local audio files directly from `SongMenu.kt`.
- [ ] **Lyrics Romanization / Transliteration Toggle**
  - Display optional Latin-script transliteration for Japanese, Korean, and Hindi lyrics in `LyricsPlayer.kt`.
- [ ] **Folder-Based Local Browser & Directory Blacklist**
  - Browse local audio by folder hierarchy and exclude ringtone/voice-note folders in `DeviceMusicIndex.kt`.

---

## 5. UI, Liquid Glass & Home Experience (`ui/`)
- [ ] **Home Screen Widget Suite**
  - Expand `MusicWidgets.kt` with a 2×2 compact vinyl widget, a 4×2 live synced-lyrics widget, and a Quick Mixes launcher widget.
- [ ] **Shareable Lyric & Spinning Vinyl Cards (`ui/player/share/`)**
  - Render high-resolution Liquid Glass lyric quote cards and short spinning-vinyl MP4 clips (using Media3 `Transformer`) for social sharing.
- [ ] **Monthly / Yearly Listening Recap Card**
  - Turn `ListeningInsights.kt` stats into swipeable recap cards (top artists, peak hours, lossless minutes).
- [ ] **Bedside / Ambient Clock Mode**
  - Add an OLED-safe ambient clock + Now Playing display with swipe gestures for desk/stand charging.
- [ ] **Gesture & Haptic Customization**
  - Add configurable double-tap seek intervals (`5s / 10s / 15s / 30s`), swipe-to-queue actions, and tactile haptic profiles in `PlayerGestures.kt`.

---

## 6. Codebase Architecture, Performance & Repo Polish
- [ ] **Localize `CastSheet.kt` (`UiStrings.kt`)**
  - Extract hardcoded English strings in `CastSheet.kt` into `UiStrings.kt` so `scripts/check_localization.py` and Crowdin stay in sync.
- [ ] **Modularize `RoomModel.kt` & `MainActivity.kt`**
  - Split `RoomModel.kt` (~184 KB) into focused state holders (`PlaybackStateHolder`, `QueueController`, `LibraryStateHolder`, `LyricsCoordinator`) for faster incremental builds.
- [ ] **Expand Unit & Compose UI Test Suite**
  - Add unit tests for `AudioDsp`, `DeviceEqualizer`, `CarLibraryCallback`, `CastOutputController`, and `NetworkRecovery`.
- [ ] **Repo & Release Hygiene**
  - Remove the leftover root `apply.patch`, audit `proguard-rules.pro` for R8 release builds, and refresh `baseline-prof.txt` for faster cold startup.
