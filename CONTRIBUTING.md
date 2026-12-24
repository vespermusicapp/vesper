# Contributing to Vesper

Bug reports, reproducible tests, accessibility improvements and focused pull requests are welcome.

## Development setup

Use JDK 21, Android SDK 37 and build tools 36.0.0. Open the project in Android Studio or use the Gradle wrapper.

```sh
python3 -m unittest discover -s scripts -p "test_*.py"
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
git diff --check
```

See [development notes](docs/DEVELOPMENT.md) for the project structure and debug-only diagnostics. Configure a private development endpoint before using diagnostics; never expose the unauthenticated receiver publicly.

## Design and engineering guidelines

- Keep the native Compose UI consistent with Vesper's glass components and artwork themes.
- Prefer existing models, components and Media3 playback infrastructure.
- Keep gestures accessible and independent of sliders, scrolling and playback buttons.
- Use real provider lyric timing; do not invent timestamps.
- Keep unfinished features behind feature flags rather than advertising them.
- Respect provider access restrictions and user privacy. Do not include credentials, session cookies, signed URLs or private test media in commits.
- Add tests for state transitions, parsers and playback logic. Test UI changes on a real device when possible.

## Translations

Vesper manages Android translations with the [Vesper Crowdin project](https://crowdin.com/project/vesper/) and the
repository's [Crowdin configuration](crowdin.yml).

### Contributing a translation

Open the [Vesper translation project](https://crowdin.com/project/vesper/) and select your language.

- The English source of truth is [strings.xml](app/src/main/res/values/strings.xml).
  Currently registered target languages are Hindi (`hi`), Marathi (`mr`), and
  Spanish (`es-ES` in Crowdin, `es` in Android).
- Translate the text, not the Android resource identifier. Preserve format
  arguments such as `%1$s` and `%2$d`, escaped percent signs, markup, and
  plural forms. Resources marked `translatable="false"` must not be translated.
- Keep wording natural and concise for the Android interface. Untranslated
  strings should be omitted from the target catalog so Android uses English.
- Submit corrections for review in Crowdin. Maintainers can also submit a
  focused PR against the corresponding `values-<language>/strings.xml` file
  when Crowdin is not yet available.
- New languages require an update to Crowdin's export language list, the
  Android locale configuration, and the in-app language picker.

Check changes locally before committing:

```sh
python3 scripts/check_localization.py
python3 -m unittest discover -s scripts -p "test_*.py"
```

### Maintainer setup (one time)

1. Use a file-based Crowdin project with English as the source and Hindi,
   Marathi, and Spanish (Spain) as target languages. The workflow uses the
   `main` Crowdin version branch and the English Android XML catalog.
   If a native Crowdin GitHub integration is already syncing these same
   files, use one synchronization method, not both.
2. Open [GitHub Actions repository secrets](https://github.com/vespermusicapp/vesper/settings/secrets/actions)
   and add `CROWDIN_PROJECT_ID` (the numeric project ID) and
   `CROWDIN_PERSONAL_TOKEN` (a token with access to the project's source
   files and translations). Keep the token private; do not put it in the
   repository, command history, pull requests or chat.
3. Ensure the repository allows GitHub Actions to create pull requests in
   [Actions settings](https://github.com/vespermusicapp/vesper/settings/actions).
   The synchronization workflow requests permission to write only repository
   contents and pull requests.
4. Once the workflow is on `main`, run **Crowdin localization** from the
   Actions tab. For the first import, select **seed_translations** to upload
   existing Android translations without downloading or replacing them.
   Review and approve the imported translations in Crowdin before starting
   normal synchronization. Skip seeding if the project already has the
   corresponding translations. Do not merge a sync PR that unintentionally removes
   existing translations before the initial Crowdin review is complete.
5. Subsequent runs upload English changes and open/update a pull request from
   `localization/crowdin` with approved translations. Sync runs when English
   resources change on `main`, daily, or on manual dispatch. Approve workflow
   runs on the translation PR if GitHub requires it; review the resource
   validation and Android CI results before merging. No auto-merge is enabled.

Maintainers can optionally use the [Crowdin CLI](https://crowdin.github.io/crowdin-cli/)
from a clean checkout of `main`. Configure credentials through environment
variables or the CLI identity file rather than hard-coding them:

```sh
crowdin config lint
crowdin upload sources --branch main --dryrun
crowdin upload sources --branch main
crowdin download --branch main --export-only-approved --skip-untranslated-strings --no-skip-untranslated-files
python3 scripts/check_localization.py
```

## Continuous integration

[Android CI](https://github.com/vespermusicapp/vesper/actions/workflows/ci.yml) runs on pull requests, branch pushes and manual dispatch. It checks translation resources, the Gradle wrapper, Python tooling tests, JVM tests, Android lint and compilation of debug and instrumentation APKs. Instrumentation tests are compiled, not executed on a hosted device. Reports and successful debug builds are retained for seven days. CI does not use release signing credentials or publish releases.

Repository administrators should add the **Android verification** job as a required status check for the main branch after its first successful hosted run. This is a separate repository setting; adding a workflow does not enforce branch protection.

## Pull requests

Describe the issue, changes, tests run, device/Android version used and any limitations. Screenshots should use non-sensitive content. Keep changes focused and avoid unrelated formatting.

Contributions to Vesper's original code are offered under GPL-3.0-only. Include required third-party notices and confirm you have the right to contribute any included code or assets.

## Sharing improvements upstream

If you improve Vesper in a fork, please consider submitting your fixes and features to the original project as a pull request. This helps the community benefit from your work. When distributing modified builds, follow the source-code, change-notice and licensing obligations in [GPLv3](LICENSE). Upstream contribution is a community request, not an additional legal restriction.

For security vulnerabilities, follow [SECURITY.md](SECURITY.md) instead of opening a public issue.
