#!/usr/bin/env bash
# Archive-only build. No APK assembly or device installation.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export ANDROID_HOME
names=()
options=()
while (($#)); do
    if [[ "$1" == -- ]]; then shift; options=("$@"); break; fi
    names+=("$1"); shift
done
if (( ${#names[@]} == 0 )); then names=(Original Material); fi
./gradlew :vesper-sdk:publishToMavenLocal "${options[@]}"
for name in "${names[@]}"; do
    case "$name" in
        # --verify on build-original-native.sh is a historical snapshot comparison.
        # The current UI evolves independently. Check its actual pack and debug pin.
        Original) bash scripts/build-original-compose.sh "${options[@]}"
                  python3 scripts/check-original-compose.py --pack-only
                  archive=ui-packs/original/native/build/distributions/Original.vesperui ;;
        OriginalSdk) ./gradlew -p ui-packs/original/sdk packUi "${options[@]}"
                  archive=ui-packs/original/sdk/build/distributions/OriginalSdk.vesperui ;;
        Material) ./gradlew -p ui-packs/material packUi "${options[@]}"
                  archive=ui-packs/material/build/distributions/Material.vesperui ;;
        Orbit|Paper|Starter) path="ui-packs/${name,,}"
                   "$path/gradlew" -p "$path" packUi "${options[@]}"
                   archive="$path/build/distributions/$name.vesperui" ;;
        *) echo "Unknown pack: $name" >&2; exit 2 ;;
    esac
    sha256sum "$archive"
done
