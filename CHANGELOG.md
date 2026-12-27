# Changelog

Notable user-facing changes to Vesper are recorded here. Versions follow the application's configured version name.

## [Unreleased]

## [0.2.5.1] — 2026-12-24

### Player and integrations
- Replaced the player options card and Cast output cards with compact, icon-led rows. System audio and wireless display routing remain available; YouTube Music catalog tracks can hand off to the official app for casting.
- Added experimental local-device Google Cast receiver source behind a local debug-only source set. The signed release does not include the Google Cast SDK; release approval requires official Cast UI compliance, licensing review and receiver testing.
- Discord integration opens authorization before showing authenticated details. Linked roles remain disabled.
- Settings selections use dedicated pages, including App language, Player layout and Lyrics appearance. Updated the playback verification UI and screenshot coverage.

### Verification
- Pinned Fastlane builds, release metadata validation, APK identity/signature checks and SHA-256 checksums. CI runs isolated Android instrumentation on API 29 and 35, including real MediaBrowser behavior, and captures localized Library, Search and Settings screenshots from the app.

### Account
- Redesigned the existing YouTube Music connection as a dedicated native screen with provider origin, loading progress and contextual actions. Retains the original session verification and explicit account confirmation.

### Settings
- Full-height wide Settings sidebar, keyboard-safe scroll clearance and fixed-height search field.
- Wide-window Settings uses a compact searchable category sidebar and independently scrolling details. Narrow windows retain the original navigation.

### Tablet layout
- Removed the floating player’s visible rim and redundant embedded footer wash; the player uses one continuous translucent surface with rounded corners.
- Reuse the full customizable player inside the floating tablet card, including Classic, Vinyl and Immersive, gestures, actual audio quality and queue sheets. Balanced safe-area margins, soft glass shadow and footer clearance.
- Tablet side player opens with artwork, hides queue/lyrics until requested, and smoothly reserves a bounded panel width. Both panes use the selected artwork-reactive or custom background. Wide Featured cards use square artwork and a capped text-and-cover layout.
- Use the full window when no track is selected and on the dedicated player, album and Settings routes. The optional active side player uses shared Vesper transport controls, queue/lyrics tabs and a hide action, without a duplicate mini-player.

### Library & settings
- Added opt-in MediaStore music discovery with permission-aware, foreground refresh and stable track identities. Automatic discovery remains separate from manual imports and private downloads.
- Added selectable portable JSON backup and previewable merge restore for supported preferences, native playlists, liked songs and optional song history. Account credentials, cached audio and local file paths are excluded.

### Playback
- Added Android Auto media browser support for locally available songs, saved copies, liked songs, recent listening, playlists and local search. Reuses the existing playback session and queue; car controllers cannot supply arbitrary media URLs. Dashboard stays audio-only.
- Prioritize foreground video preparation over speculative audio quality upgrades and queue buffering. Audio-only lookahead is metadata-only; reuse verified landmarks, bound silent fingerprint decoders, and mount the provisional video surface before preparing. Keep the current audio audible if the visible video cannot render a frame. Add a short dwell for adaptive buffer/preload targets and detailed deck-stage diagnostics.
- Improve music-video matching using title, artist channel, duration, official-video metadata, artwork and independent audio fingerprint verification. Parallel candidate checks and reused fingerprints reduce startup work.
- Preserve video-mode intent across navigation and background/foreground handoffs. Prepare the next video's candidate and a bounded startup buffer when possible, start at an adaptive resolution, and upgrade toward Full HD after a stable start. Keep audio playing while the video prepares and blend the handoff.
- Added music videos: the player's video button finds the matching YouTube video for the current song, remembers it, and switches between song and video. Leaving the app continues as audio. Video playback prioritizes Full HD when supported, falls back to adaptive quality on stalls, and uses a lower resolution under metered Data Saver. The landscape player has transparent lyrics, fit/fill controls, pinch zoom, two-finger panning, and a live ambient glow in unused space.
- Align music-video and song timelines using bounded, on-device spectral audio fingerprints, including a progressive indexed first match, reuse of available primary-playback fingerprints, and later landmarks where available. Materialize a separate video-timed lyric document, transforming every line, word/syllable and backing-vocal timestamp while keeping original audio lyrics unchanged. Lyric taps use the video-native timestamp; inserted scenes and cuts trigger extra bounded landmark refinement instead of guessed continuous timing. Data Saver skips additional fingerprint probes.
- Added bounded automatic recovery for recognized temporary remote playback failures, waiting for validated connectivity and preserving the queue, position and play intent. Includes a Settings toggle; account denials and other terminal failures are not retried by this policy.
- Added opt-in, bounded in-memory reuse of eligible FLAC byte ranges across playback decks, requiring fresh authorized responses and strong representation validators. No FLAC disk cache; incompatible or unverified responses are not reused.
- Added opt-in metered-network Data Saver with optional lower default streaming quality, reduced remote speculative work, deferred automatic lossless upgrades and liked/smart download holds. Manual choices and in-flight downloads remain supported.
- Adaptive network-aware buffering and native playlist preload targets based on connection validation, metering, passive upstream read measurements, audio bitrate and playback speed. Settings toggle restores fixed buffering; local playback thresholds and selected quality are preserved.
- Experimental, opt-in shared bounded audio-byte cache for eligible versioned progressive audio, reused by primary playback, preloading and crossfade. Configurable 128 MiB–1 GiB, off by default, clear controls, explicit freshness checks and cache-read counters. HLS, SABR, FLAC and temporary clip export retain their existing transports.
- Fixed streaming cache response-header forwarding, added per-resource cleanup and byte-exact disk-failure fallback, and verified the shared cache using isolated Android instrumentation tests.

### Home
- Animate cards as they enter or leave the visible viewport in vertical and horizontal Home lists, with scroll-linked opacity, scale and offset.
- Removed the About popup and information icon from Home. Settings → About is the dedicated app information page, with branding, version, project links, licensing and update controls.
- Refined the Home and Library layout picker with distinct previews, accessible selection, press animations and a separate removal action. Automatic follows shelf defaults; mood and genre widgets support every concrete layout, with adaptive grids and safe partial pages.
- Speed Dial, Recently played, Made for you and Mood sessions are opt-in widgets. Add them from Customize Home; existing explicit widget choices and pins are preserved on upgrade. Reset restores the new defaults.

### Now playing
- Swipe upcoming queue songs left or right to remove them. Retain the reorder grip and accessibility removal action; protect the current song and leave playlist editing unchanged.
- Music clips now support up to 60 seconds, including reactive audio analysis. Lyrics-only exports use animated text and a subtle song-title watermark without artwork; Hybrid shows artwork and lyrics together throughout.
- Refined music clip editor with compact icon controls and a Liquid Glass trim bar. Preview and MP4 share eased lyric scrolling, provider-timed word highlights, artwork-tinted backgrounds and cleaner story typography.
- Group sharing by installed application, with dynamically discovered link, clip and supported story destinations; no duplicate app icons or guessed private activity names.
- Share sheet inherits the frosted Vesper material, with artwork header, Liquid Glass timestamp switch, unboxed action icons and animated feedback. Dedicated link, external share and video icons, a separate timestamp row and more generous spacing. Android sharing targets remain intact.
- Redesigned song options with a fixed artwork header, flat action strip, grouped actions, bold rounded Material Symbols and animated press/expand feedback. All existing actions remain accessible.
- Replaced the Immersive metadata card with an edge-free smoky artwork-tinted wash extending down behind the controls.
- Immersive player shows only Lyrics and Queue in the bottom mode selector.
- Cleaner player controls with a prominent play/pause lens, flat secondary actions, icon-first player/lyrics/queue tabs with active-only labels, larger adaptive artwork and clearer track typography.
- Refined track motion and stable artwork decode sizing during the artwork-to-lyrics transition. Compact codec-only quality badge and adaptive spacing around transport controls. Retains the vinyl seek wheel, immersive layout, gestures and existing playback behavior.

### Languages
- Consolidate resource-backed UI text into Android strings.xml catalogs, including widget labels and non-Compose messages, and configure Crowdin for English, Hindi, Marathi and Spanish. Untranslated strings fall back to English.
- Initial offline localization for English, Hindi, Marathi and Spanish, with system default and Android per-app language support. Settings, navigation and selected Home, Library, Search and font-picker labels are translated; remaining screens use English.

### Appearance
- Optional Google Fonts picker with a searchable catalog, full license review before downloads, local license records and offline app typography. Refresh the full open-source Google Fonts catalog, including Noto families, without an API key; use the saved list offline.

### Settings
- Reorganized Settings into a searchable category directory and dedicated pages with quieter native rows. Existing settings, dialogs and playback controls are preserved.
- Refined Settings with bold rounded Material Symbols, unboxed category icons, stronger typography and animated press feedback.
- Smooth directional Settings entry, category and Back transitions with independent page scroll positions and restored directory search. Existing animated option sheets remain available.

### Extensions
- Temporarily disabled experimental extensions in ordinary builds while the runtime and SDK undergo further verification. Previously installed extension data is retained; developers can explicitly opt in on debug builds.

### Library
- Separate in-app network downloads from imported device music, and simplify the Downloads section.

### Experimental integrations
- Add first-time MCP permission setup, verified notification and overlay permissions, admin-only browser pairing, and a persistent installation identity with a private enrolled device credential instead of pasted Android access codes. MCP permission and connection requests can appear in a small Android overlay with notification fallback. OAuth clients are authorized separately; gateway restarts require browser re-pairing.
- Opt-in Android AppFunctions for the existing playback session: current track, upcoming queue, resume, pause, next and previous. Requires a supported Android 16+ device and an authorized assistant.

## [0.2.5.0] — 2026-12-14

### Performance and startup
- Animated Vesper startup branding and readiness-based Home reveal.
- Android Baseline Profiles, R8 minification and resource shrinking.
- Reduced fluid animation allocations, checkpoint writes and idle audio processing; adaptive frame pacing.
- Improved synchronization for source handoffs and track transitions.

### Interface and search
- Compact playback quality selector with Material Symbols, animated active-format highlight and checkmark.
- Shared frosted glass bottom sheets on supported Android versions.
- YouTube Music suggestions while typing; full search only after submission. Removed background lossless catalogue lookups from search; playback-time lossless matching remains supported.
- Hide unknown-quality badges instead of showing placeholder labels.

## [0.2.0.0] — 2026-12-14

### New · Lossless listening
- Play FLAC through supported, authorized lossless sources when a compatible recording is available. Vesper can start with the regular stream while checking for a lossless match.
- Switch between supported Opus, AAC and FLAC formats from the player’s Liquid Glass quality sheet. Choices show actual resolved codecs and bitrates rather than generic Auto, High and Low labels.
- Inspect the active stream’s codec, sample rate, channels and reported bitrate. FLAC also shows bit depth, decoded PCM bitrate and compressed file average when measurable.
- Player badges distinguish the format actually playing from a catalogue match; high-resolution lossless is indicated when the reported format qualifies.

### Improved · Playback and quality
- Buffered same-track quality handoffs prepare the replacement stream silently and align it with the playing audio before a short blend. This works independently of song-to-song crossfade.
- Improved synchronization with future-position buffering, muted clock correction and bounded retries for automatic lossless upgrades.
- Manual format choices are respected for the current track instead of being immediately overridden by an automatic upgrade.
- Expanded playback-time catalogue matching while retaining title, artist, duration and recording-version checks. Animated search rows and matching hints make available candidates easier to identify.
- Smoother playback progress and control transitions, with the quality sheet staying open while a replacement format prepares.
- If a candidate cannot be prepared, verified or synchronized, Vesper can continue using the current compatible stream.

### Improved · Offline lyrics
- New downloads save available synchronized lyrics alongside the audio, including word timing, translations and romanization when supplied by a provider.
- Downloaded lyrics are stored separately from the temporary cache and associated with the saved audio copy, so the player can find them offline.
- The download notification reports lyric finalization. Missing lyrics do not prevent a valid audio download from completing.
- Deleting a saved audio copy also removes its associated lyrics.

### Security and reliability
- Updated Ktor to 3.6.2, including upstream fixes for cookie handling and sensitive headers across redirects.
- Patched Android Lint’s independent tool classpath: Guava, Bouncy Castle, Apache Commons Lang and Apache HttpClient. Previous build and runtime security pins remain in place.
- Updated release automation and pinned GitHub Actions to immutable commit hashes.
- Redacted signed FLAC redirect details in diagnostics and excluded the token-debug activity from production builds.
- Improved Android 8 compatibility and support for four-part release versions in the updater and changelog.

### Availability and upgrade notes
- Lossless availability depends on recording matches, source authorization, network conditions and compatible media. A catalogue match alone does not guarantee FLAC playback.
- Seamless switching depends on buffering and synchronization; some recordings may remain on their original stream.
- Offline lyrics apply to new downloads; older downloads are not automatically backfilled.
- Existing versions that only understand three-part version tags may not detect this release in-app. Install the signed APK from GitHub Releases manually once it is published, using the same signing key as the previous installation.
- The phone/tablet APK retains responsive layouts; dedicated Wear OS packaging and device-level verification are separate work.

## [0.1.2] — 2026-12-12

### Security · Dependency maintenance
- Updated Android Gradle Plugin to 9.5.3 and patched vulnerable build-classpath dependencies: Guava, Bouncy Castle, jose4j, JDOM2, Commons Lang and Apache HttpClient.
- Updated the Android Guava dependency and the unit-test JSON-java dependency to patched versions.
- Enabled weekly GitHub Actions dependency updates alongside Gradle updates.
- No changes to playback, streaming, downloads, authentication or UI logic.

## [0.1.1] — 2026-12-11

### New · Playback
- True crossfade: choose a 3–12 second overlap for smooth transitions between tracks. Adaptive crossfade can analyze available local and downloaded audio to choose the overlap.
- Native gapless playback when crossfade is off, with next-track preloading where supported by the audio format and buffering.
- Sleep timer with 15, 30 and 60 minute options.
- Mood sessions: choose a mood and target duration, build a playlist from listening history, saved tags and optional online picks, then play or save it.

### New · Offline downloads
- Download individual songs, entire albums, playlists, liked songs and smart picks based on listening history.
- Choose low, medium or high quality; available formats and actual bitrates are shown in track lists and quality details.
- Persistent download queue with pause, resume, cancel, retry, reorder, duplicate prevention, progress notifications and support for two simultaneous downloads.
- Dedicated Downloads manager with storage breakdown, quality and automation settings, saved copies, integrity checks and damaged-file removal.
- Downloads include available cover artwork and synchronized lyrics. Healthy saved copies are preferred for offline playback.
- Interrupted downloads resume from validated byte ranges or completed media segments. Supported HLS and SABR streams can be saved when available; compatible plain audio files can use parallel ranges.
- Download compatible HTTPS audio or HLS links, with Wi-Fi-only options and provider/account availability checks.

### New · Audio & sound
- Per-output equalizer profiles remember your settings for different audio devices, with automatic or manual selection and a default fallback.
- Improved volume normalization with adjustable strength and peak protection, preserving musical dynamics without boosting quiet audio.
- Adaptive overlap handling for short tracks, buffering, seeking, focus changes and queue edits.

### New · Sharing
- Share song links, optionally at the current playback position, through supported apps.
- Create music-story clips with customizable player artwork and lyrics, when the required audio and timings are available. Export and sharing depend on device and source compatibility.

### Improved · Appearance & devices
- Responsive layouts for compact phones, landscape, tablets, foldables and large windows. A compatibility layout is available for watches and TV; dedicated device testing is still ongoing.
- Lightweight Liquid Glass rendering is the default, with the original full backdrop refraction available in Settings → Background.
- Liquid backgrounds mix from black into the current artwork colors, blend between songs, and dissolve back to black when playback is dismissed.
- Paused backgrounds settle instead of continuously rendering. Existing solid, gradient and monochrome options remain available.
- Improved album banner contrast, simpler album controls, and compact quality information.
- Cover-art editing is reserved for your own Vesper playlists rather than albums or generated mixes.

### Improved · Performance
- Lower graphics workload and memory usage through a lightweight glass pipeline and adaptive fluid frame pacing.
- Reduced unnecessary UI recomposition, cached Home shelf calculations and size-aware artwork decoding for small thumbnails.
- Shared artwork decoding and bounded caches reduce repeated work.
- Playback position updates stop when paused or the interface is in the background.
- Independent stream requests no longer wait on one global resolution lock, helping playback and preloading coexist.

### Fixed · Reliability
- More resilient download resume when server validators are missing, improved failure feedback and safe handling of incomplete or damaged files.
- Better crossfade recovery when incoming audio is not ready; safe fallback to normal playback when needed.
- Fixed a catalog cache race that could reuse a completed request during a forced refresh.
- Smoother liquid color transitions without abrupt flashes, including interrupted transitions.
- Improved playback and download diagnostics, with account-scoped stream validation preserved.

### New · Updates
- Update checks now use the Vesper Music GitHub repository.
- In-app release notes show version tags, categories and complete changelog history, including an automatic What's new screen after an update.
- Release notes are bundled for offline viewing.
- Vesper checks for updates once when launched, downloads available verified APKs into private app storage, and offers an in-app Install update button. Android handles installation confirmation; downloaded updates do not install silently.

### Notes
- Online playback, download formats, lyrics and sharing depend on source availability and authorization.
- Crossfade and gapless playback depend on compatible audio, buffering and device support.
- Full glass refraction uses more graphics resources; lightweight mode is recommended for lower-end hardware.
- Haptic JSON import and recording are experimental debug-only tools, not part of the stable user feature set.

## [0.1.0] — Initial release

### Added
- Manual GitHub update checks with release notes and signed-release APK links.
- Native Android playback of imported audio and supported authorized online audio.
- Customizable Home, search, library, saved music, editable playlists and listening history.
- Liquid Glass-inspired controls and artwork-reactive backgrounds.
- Vinyl, Classic and Immersive player layouts, plus three mini-player styles.
- Player and mini-player gestures, animated disc exchanges and player collapse transitions.
- Liquid glass seek bars, including a circular vinyl seek control.
- Synchronized lyrics with provider-supplied timing and appearance customization.
- Adaptive home-screen widget with playback controls and optional synchronized lyrics.
- Playback quality controls, equalizer, balance, volume leveling, skip silence, speed and pitch.
- On-device listening insights and personalized local mixes.
- First-launch spotlight onboarding, contextual tips and a replay option.

### Changed
- Home song rows no longer show three-dot menus; hold a song to open its options.
- Clarified GPLv3 licensing and upstream contribution guidelines.

### Release notes
- Downloads and Sleep timer are hidden pending completion; previously imported audio remains available.
- Online services, account login and lyric availability depend on their providers.
- Widgets and older Android devices use simplified visual effects.
- True crossfade is not included.
