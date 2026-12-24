# Fastlane

This directory contains optional local build/test automation and store-compatible metadata. GitHub Actions remains the required verification and signed-release pipeline.

Install Ruby and Bundler, then run from the repository root:

```sh
bundle install
bundle exec fastlane android test
bundle exec fastlane android debug
bundle exec fastlane android device_test
bundle exec fastlane android build_release
```

The release lane only assembles an APK; it does not sign or publish it. Use the existing protected release workflow for signed public releases. Do not commit store API credentials or signing keys.

`metadata/android/en-US/` uses the conventional Fastlane/F-Droid structure. Its changelog filenames are Android version codes, not version names. Add an original app icon and rights-cleared screenshots under `images/` when preparing the store listing. This metadata does not imply that Vesper is published on, or has been accepted by, F-Droid or Google Play.
