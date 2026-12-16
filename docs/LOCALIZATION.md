# Interface localization

Vesper supports English, Hindi, Marathi and Spanish in the initial localization release.
Select Settings > Appearance > App language, or Android's per-app language settings on Android 13 and later.
System default follows the device. On Android 8–12, Vesper stores the chosen UI locale locally and recreates its activity.

## Coverage
Core settings directory, category headings and many settings rows, navigation accessibility labels,
selected Home, Library, Search and player controls, and the font-license acceptance interface.
Untranslated text falls back to English. Lyrics, song/artist names, remote catalog results,
font licenses, stable shelf identifiers and user data are not translated. Interface language does
not set the music provider's region.

## Contributing translations
The default strings live in app/src/main/res/values/strings_ui.xml; translated resources live
in values-hi, values-mr and values-es. Add corresponding keys in the default and translated
files, reference resources via stringResource or the application-owned label lookup in UiStrings.kt,
and keep locale tags in locales_config.xml and AppLanguage. Do not translate identifiers used
for routing, saved data, queries or song metadata. Preserve formatting placeholders and original license text.
Native-speaker review and device layout tests are welcome, especially for long labels and custom fonts.
