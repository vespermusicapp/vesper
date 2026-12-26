# Vesper privacy policy

**Last updated:** 14 December 2026

This policy describes the data handling implemented in Vesper 0.2.5.0. It covers the Android application, not the independent services it connects to.

## Data stored on your device

Vesper stores application preferences, Home layout, onboarding progress, saved music, playlists, imported-audio metadata and artwork, playback queue and position, and listening history and statistics. It also caches catalog and artwork data to improve loading. Eligible progressive audio may be temporarily cached in private app cache storage (off by default; opt in using Settings). Cached audio is separated by account session and actual audio representation, and is only read after normal stream resolution. Reuse requires explicit response freshness and is capped at 15 minutes. Signed URLs and credentials are not stored in the audio cache. Adaptive buffering uses in-memory connection capabilities and passive byte/read-time measurements; it does not run speed tests or retain network names. Clearing the cache or changing accounts invalidates old entries; physical cleanup waits for active readers to close. Downloads are separate. Audio selected from your device is accessed using Android's document picker. Vesper does not request unrestricted storage access.

The app does not require a Vesper account. Listening insights are calculated on-device. Some preferences and library metadata may be included in Android's system backup when enabled. The configured backup exclusions cover the private WebView directory, account preferences, saved playback queue and listening history; the insights database and certain caches are kept in the app's no-backup directory. Vesper does not provide its own complete cloud backup service.

## Online services

Using online search, browsing or playback sends relevant requests to YouTube Music, Google and media/artwork hosts. Requests may include search terms, catalog or track identifiers, playback context, IP address and network or client information. Those services process requests under their own policies.

When you press the video button, Vesper sends the song title and artist to YouTube search and requests the matching video without your account session. The matched video identifier is kept on the device. While a remote catalog song is playing in the foreground on an unmetered connection, Vesper may prepare its video and a bounded first audio fingerprint match in advance. Imported local songs are searched only when you explicitly press the video button. Video lyric synchronization may make additional bounded audio-only stream requests using the existing media resolution and authorization paths. Fingerprints can reuse decoded PCM from the primary playback pipeline when available. Fingerprints and decoded audio are computed locally, held in memory, and not sent to any fingerprinting service. The video ambient effect samples tiny frames on-device only when the picture leaves unused space; it does not store or upload those frames. Verified timestamp anchors are stored in a bounded, device-only, no-backup cache keyed by hashed song, source, video, account scope and durations; it contains no raw audio, lyrics, titles, account tokens or resolved URLs. Signed playback URLs are retained briefly in memory only. Additional fingerprint probes are skipped in metered Data Saver mode.

If you optionally connect a YouTube Music account, Google's sign-in page runs inside an app-private WebView. Session cookies and account context are used for Music-origin requests and account verification. Vesper does not provide its own password form, and the separate anonymous audio-resolution client does not receive the account cookies. Account display information may be shown in Settings.

When lyrics are requested, Vesper may send song title, artist, album, duration, track or video identifier and relevant catalog identifiers to YouTube Music/captions and community lyric services, including LRCLIB, Better Lyrics, Unison, SimpMusic, Paxsenix, iTunes search and LyricsPlus mirrors. QQ Music and KuGou results may be accessed through Better Lyrics. Each provider receives the information needed for its lookup; network requests also disclose ordinary connection information such as IP address. Account cookies are not forwarded to these external lyric services. Widget lyrics may trigger lookups independently of the full player.

Playback-time lossless catalogue matching may send track titles, artist names, and relevant identifiers to Monochrome. Authorized playback may use a short-lived verification session and requests to media hosts. Session verification uses an embedded WebView and the service’s challenge provider; session credentials are stored using Android Keystore-backed encryption in app-private storage. Vesper does not treat a catalogue match as proof of access.

New audio downloads may automatically request available lyrics and store them, including timing and translations where provided, with the saved audio copy in private application storage.

Provider availability, retention and privacy practices are controlled by those providers. Vesper does not control how they handle requests.

Automatic and manual update checks send a request to GitHub’s public releases API. No account token, listening history or library information is sent; ordinary network connection information is visible to GitHub. Release APKs and checksums may be downloaded into private application storage and verified before Android presents an installation confirmation.

## Optional feedback

If you choose to submit feedback, your ratings, written comments, app version and Android version are sent to Google Forms. Google receives ordinary network information such as your IP address. No account details or listening history are attached. Feedback prompts and dismissal timing are stored locally. Submission is optional.

## Permissions

| Android permission or capability | Purpose |
| --- | --- |
| Internet and network state | Online catalog, streaming, artwork, lyrics and network-aware audio quality |
| Media playback foreground service | Continue playback while the app is in the background |
| Data synchronization foreground service | Complete user-requested downloads |
| Install packages | Present Android’s confirmation for verified application updates |
| Notifications | Playback controls and media notifications where permitted |
| Document picker | Read audio, artwork and playlist files selected by you; write user-requested playlist exports |

Home-screen widgets display playback metadata and optionally lyrics on the launcher. Background motion can use device motion sensors. The current manifest does not request location, contacts, microphone or camera permissions.

## Diagnostics

Release builds disable Vesper's custom debug error reporter. Debug builds automatically queue and attempt to send sanitized error reports to the development HTTPS endpoint configured in the source code. These can contain a random event ID, component, operation, exception type, numeric error code, project-only stack frames, Android SDK and app version. The reporter is designed not to include song titles, search queries, user identifiers, exception messages, URLs, cookies or authorization headers.

Debug builds are for development only. Debug reports are bounded locally and the supplied receiver retains up to 5,000 unique reports. Network infrastructure may separately retain connection logs. Do not publish debug builds as the public release.

## Experimental MCP Connect

MCP Connect is off by default. Connecting sends a pairing key to your chosen HTTPS gateway and opens a WebSocket. The gateway can see OAuth codes, tokens, commands and returned data, so use only an operator you trust. Approving read access shares current title, artist, playback status, position and duration with the connected client. Separate queue access shares up to 20 upcoming titles and artists and whether more tracks follow. Control access permits playback and queue changes. Separate scopes let a client search for music, read your local playlists, edit or delete them, or upload cover image bytes. The foreground service stays active after closing Vesper and retries temporary network failures. Android displays a quiet notification for this service. Vesper holds grants in memory. After a successful connection it saves the access code encrypted on this phone, outside backups. Vesper reconnects a saved Admin connection when you open the app unless you disconnected it. Use Forget saved code in Settings → MCP to remove it. A Client code gives a second Vesper app read-only access to the current track and upcoming queue for one hour. Revoke individual grants in Settings → MCP, or disconnect the host in Settings or from its notification to revoke all access. Data already received by a client is subject to its own retention policy.

## Optional UI extensions

Extensions are selected through Android's document picker, validated locally and stored in private no-backup storage. Installed extensions are disabled by default and can be removed or disabled in Settings. This initial declarative format does not evaluate JavaScript, access account or playback information, read files, make network requests, or execute arbitrary Android code. Extension buttons only navigate to the specified supported Vesper screens after a user taps them.

## Optional Google Fonts

A searchable catalog is bundled locally and refreshed from public Google Fonts website metadata and the public Google Fonts repository reference when the picker is opened (at most once per day after a successful refresh, or manually). The saved catalog is used when offline. Selecting a family requests its public metadata and license from Google's public fonts repository over HTTPS. Font binaries are requested only after explicit license acceptance. No account credentials or music data are sent. The font, license text and local acceptance record remain in private no-backup storage. Choosing System default resets the font; inactive cached font files are removed on the next process start.

## Your choices

- Use imported local audio without connecting an online account. Lyrics and other online features can still make network requests when used.
- Disconnect YouTube Music in Settings to disable the session and clear the app's private WebView cookies and storage. This does not delete your Google account.
- Clear listening history from Library and listening statistics from Vesper Insights.
- Delete Vesper's local data through Android's application settings or uninstall it. Files exported or stored outside the application and existing system backups may remain.

There is no Vesper advertising SDK or custom production analytics reporter in the reviewed source. Third-party services may have their own data collection and policies.

## Questions and changes

For general privacy questions, use the repository's issue tracker without posting personal data. Report sensitive issues privately as described in [SECURITY.md](SECURITY.md).

This policy must be kept in sync with changes to data handling. Before public distribution, the maintainer must review it, provide an appropriate privacy contact and publish it at a stable public URL if required by the distribution channel.

### Portable backups

Optional backups are user-selected JSON documents containing supported preferences and portable music metadata. Listening history is opt-in. Files are not encrypted; Vesper writes them only to the destination selected by the user. The schema excludes account credentials, cookies, signed audio URLs, local file paths and cached/downloaded audio. Restore previews additions and imports selected history into the current app account scope.

### Automatic music scanning

If enabled by the user, Vesper requests Android audio read access (legacy storage read access on older Android versions) and reads MediaStore music metadata locally. The discovered index is held in memory, refreshed while the app is visible, and cleared when disabled or permission revocation is detected. Discovery itself does not copy, delete or upload files. Manual imports, playback history and user-created playlists retain their existing storage behavior.


## Experimental Discord presence (local developer builds only)

Discord account linking is optional. The official SDK handles OAuth authorization; access credentials are used in memory, and the app-scoped refresh credential is encrypted with Android Keystore in non-backed-up storage. When separately enabled, the current track title and optional artist, playback progress and public cover image may be sent to Discord. Disconnect removes the local saved session and stops sharing. Users may revoke the grant in Discord settings. No raw Discord session token or password is requested.


## Discord account linking and Linked Roles

Discord account linking in normal builds is optional and uses public-client OAuth2 with PKCE. The app requests identity only for basic linking. If you separately authorize sharing Linked Roles statistics, Vesper sends the displayed last-30-day listening minutes, qualified plays, unique songs and active days to Discord, together with an opt-in connection flag. No song titles, listening history, file paths or email are sent. Statistics are manually updated and self-reported. A scoped refresh credential is encrypted in non-backed-up device storage; access credentials are in memory. You can remove role data in Vesper or revoke the grant in Discord. Disconnect clears the local credential.
