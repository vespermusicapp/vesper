#!/usr/bin/env bash
# Opt-in debug test: build both APKs incrementally and install without clearing data.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export ANDROID_HOME
export PATH="$ANDROID_HOME/platform-tools:$PATH"
device=(adb)
if [[ -n "${ANDROID_SERIAL:-}" ]]; then device+=(-s "$ANDROID_SERIAL"); fi
[[ "$("${device[@]}" get-state)" == device ]] || { echo "Connect and authorize one Android device (or set ANDROID_SERIAL)." >&2; exit 1; }
python3 scripts/check-standalone-original.py
./gradlew :vesper-sdk:publishToMavenLocal :app:assembleDebug --console=plain "$@"
./gradlew -p ui-packs/original/android assembleDebug --console=plain "$@"
"${device[@]}" install -r app/build/outputs/apk/debug/app-debug.apk
original_apk="$(python3 - <<'META'
import json
from pathlib import Path
metadata = Path("ui-packs/original/android/build/outputs/apk/debug/output-metadata.json")
entries = json.loads(metadata.read_text())["elements"]
assert len(entries) == 1, "Expected one universal Original debug APK"
apk = metadata.parent / entries[0]["outputFile"]
assert apk.is_file(), f"APK not found: {apk}"
print(apk)
META
)"
"${device[@]}" install -r "$original_apk"
"${device[@]}" shell am start -W -n app.vespermusic.original/vesper.original.android.OriginalActivity
echo "Original installed. The APK renders independently."
