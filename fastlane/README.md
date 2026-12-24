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
| `build_debug` / `ci` | Check, test, lint, build debug and instrumentation APKs; verify package, version and debug signature; write SHA-256 |
| `device_test` | Run deep Android instrumentation on a disposable emulator using the isolated `.cachecheck` package |
| `screenshots` | Run real native UI navigation with Screengrab; capture and validate the Library, Search and Settings screens |
| `deep_test` | Combine device tests and screenshots |
| `build_release` | Verify and build unsigned release APK and AAB; create checksums, never publish |

```sh
bundle exec fastlane android deep_test
bundle exec fastlane android screenshots locales:en-US,hi-IN,mr-IN,es-ES
bundle exec fastlane android build_release
```

Set `VESPER_OFFLINE=1` to build without dependency downloads after caching all dependencies. Device and screenshot lanes require exactly one connected **disposable emulator** and reject physical devices. They use an alternate application ID and never clear or replace the installed Vesper app. Local test fixtures contain fictional titles and empty placeholder files, not audio recordings, credentials, or user-library content. Screenshot-only permissions are merged only into the isolated debug APK; ordinary debug and release APKs do not include them.

GitHub Actions runs the verification lane plus isolated device suites on API 29 and 35. On API 35 it captures four locales and retains JUnit/HTML reports and PNGs in the `android-device-api-35-reports` artifact. Generated screenshots live in `fastlane/test_output/screenshots` and are not automatically committed or published. Review them before copying rights-cleared screenshots into listing metadata. Actual Android Auto head-unit compatibility must still be tested on a Desktop Head Unit or safely parked display.

Fastlane's version-code changelog lives at `metadata/android/en-US/changelogs/6.txt`. Store-compatible listing metadata is checked locally. The existing protected, tag-triggered GitHub Actions workflow remains responsible for signing and publishing official GitHub releases; Fastlane has no automatic store-upload or signing-secret handling. Test-only Screengrab is MIT-licensed, as is Fastlane; neither is part of the production app binary. Do not commit private signing material or developer credentials.
