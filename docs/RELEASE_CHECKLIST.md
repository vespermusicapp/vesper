# Release checklist

Use the [changelog](../CHANGELOG.md) as the canonical source of release notes.
Before tagging a release:

- Verify the version name and monotonically increasing Android version code.
- Update Fastlane listing metadata and the changelog named for the Android version code.
- Run `python3 -m unittest discover -s scripts -p 'test_*.py'`.
- Run `bundle exec fastlane android ci` and `bundle exec fastlane android build_release`.
- Run the isolated API 29 and API 35 emulator suites via CI; inspect the real localized screenshot artifacts.
- Review Android Auto browser/session tests and verify compatibility with a parked head unit or Desktop Head Unit before claiming certification.
- Review the resolved dependency graph and GitHub security alerts.
- Check licenses, required notices, privacy disclosures and provider authorization before distributing.
- Test upgrades from the previous signed release and fresh installation on supported devices.
- Test offline playback, lyrics, downloads, account disconnect, playback interruptions,
  quality switching, search, widgets and responsive layouts with authorized test content.
- Confirm debug-only diagnostics and token tools are excluded from public builds.
- Verify the existing release environment, signing certificate and protected signing secrets.
  The release workflow in `.github/workflows/release.yml` describes the required configuration.
- Verify the APK package name, version, signature and checksum. Never publish the debug
  or unsigned APK as a production release.
- Commit the reviewed source to the intended release branch, create the matching version
  tag, and push the tag only when ready to publish. The workflow builds, signs and publishes.
- Check the published artifact and corresponding source, and confirm the dependency graph
  is refreshed on the default branch.

For 0.2.0.0, existing three-component update clients may require a one-time
manual installation of the signed release APK.
