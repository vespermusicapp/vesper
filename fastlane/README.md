# Fastlane: Android automation

Vesper pins Ruby-compatible Fastlane and transitive gems in `Gemfile.lock`. Install Ruby 3.3.8, Bundler 4.0.22, Java 21 and the Android SDK (platform 37.0, build-tools 36.0.0). Run in the repository root:

```sh
bundle install
bundle exec fastlane android check
bundle exec fastlane android auto_test
bundle exec fastlane android ci
```

| Lane | What it does |
| --- | --- |
| `check` | Validate localization, Python tooling, release notes and listing metadata |
| `test` | Run all JVM tests and Android lint |
| `auto_test` | Run targeted Android Auto unit tests |
| `audio_test` | Target EQ, DSP, leveling, crossfade, haptics, seek behavior and settings tests |
| `integration_test` | Target Discord account configuration/presence payloads, MCP and settings navigation |
| `feature_test` | Run those focused suites plus Android Auto in one Gradle invocation |
| `build_debug` / `ci` | Check, test, lint, build debug and instrumentation APKs; verify package, version and debug signature; write SHA-256 |
| `device_test` | Run deep Android instrumentation on a disposable emulator using the isolated `.cachecheck` package |
| `screenshots` | Run real native UI navigation with Screengrab; capture and validate Library, Search, Settings, Integrations (disconnected Discord), Playback, Equalizer, sleep timer, haptics and App language screens |
| `deep_test` | Combine device tests and screenshots |
| `build_release` | Verify and build unsigned release APK and AAB; create checksums, never publish |

```sh
bundle exec fastlane android feature_test
bundle exec fastlane android deep_test
bundle exec fastlane android screenshots locales:en-US,hi-IN,mr-IN,es-ES
bundle exec fastlane android build_release
```

Set `VESPER_OFFLINE=1` to build without dependency downloads after caching all dependencies. Device and screenshot lanes require exactly one connected **disposable emulator** and reject physical devices. They use an alternate application ID and never clear or replace the installed Vesper app. Local test fixtures contain fictional titles and empty placeholder files, not audio recordings, credentials, or user-library content. Screenshot-only permissions are merged only into the isolated debug APK; ordinary debug and release APKs do not include them.

GitHub Actions runs the verification lane plus isolated device suites on API 29 and 35. On API 35 it captures four locales and retains JUnit/HTML reports and PNGs in the `android-device-api-35-reports` artifact. Generated screenshots live in `fastlane/test_output/screenshots` and are not automatically committed or published. Review them before copying rights-cleared screenshots into listing metadata. Actual Android Auto head-unit compatibility must still be tested on a Desktop Head Unit or safely parked display.

Fastlane's version-code changelog lives at `metadata/android/en-US/changelogs/6.txt`. Store-compatible listing metadata is checked locally. The existing protected, tag-triggered GitHub Actions workflow remains responsible for signing and publishing official GitHub releases; Fastlane has no automatic store-upload or signing-secret handling. Test-only Screengrab is MIT-licensed, as is Fastlane; neither is part of the production app binary. Do not commit private signing material or developer credentials.


### Recent feature verification

Ordinary Fastlane builds, isolated device tests and GitHub build workflows explicitly set
`-PvesperDiscordLocal=false`. Discord OAuth account linking remains part of the normal Vesper
app, while Linked Roles remain disabled and native Rich Presence requires a separately configured,
approved local debug SDK. No OAuth account, token, SDK archive, or signing secret is needed for
the test lanes. The archive gate checks ordinary APK/AAB entries for Discord native libraries and
AARs before release or artifact upload. Actual live activity publication and hardware haptic feel
still require opt-in manual testing. Chromecast needs a compatible receiver, and Android Auto needs
a head unit/DHU to validate real integration. Tests do not authorize a Discord account or share stats. The authenticated Discord detail screen requires a manual account-linking test; CI captures only the disconnected integration directory.

The feature lane is intended for quick local checks; `ci` runs the complete JVM suite and lint,
and the emulator job captures the expanded screenshot set. CI remains the preferred place for
resource-heavy full builds. No lane publishes or installs to a personal phone.

### Discord CI delivery

Configure the following GitHub Actions secrets (not Gradle properties, app settings, or source files):

| Secret | Channel purpose |
| --- | --- |
| `DISCORD_RELEASE_WEBHOOK` | Verified, signed APKs |
| `DISCORD_ERRORS_WEBHOOK` | Failed workflow jobs and steps, with GitHub run links |
| `DISCORD_SCREENSHOTS_WEBHOOK` | Every generated isolated-emulator PNG, including failure screenshots |

Pushes to `main` and manual runs selected on `main` build, sign, verify and retain release-mode APKs, then post them to Discord. Tags starting with `v` additionally create official GitHub releases as before. Feature branches and pull requests also produce an unsigned release-mode APK when verification passes, retained as a CI artifact rather than posted as an installable build. They do not access the release signing lane. Signed snapshots retain the existing app ID and version code; they are not new versioned GitHub releases. A Discord attachment rejected for size is replaced by the relevant GitHub artifact/release link. Artifact links can require GitHub sign-in and expire after 14 days; tagged release links are permanent.

The separate failure workflow runs from the default branch after monitored workflows complete. It reports failed step names and job links, not raw logs or signing/OAuth credentials. Screenshots are sent only on repository push/manual CI runs, from the disposable test emulator; fork PRs never receive webhook secrets. No webhook URL is committed. Rotate exposed URLs in Discord, then replace the corresponding repository secrets. No local APK build or physical-device screenshot is sent automatically.
