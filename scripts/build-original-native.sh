#!/usr/bin/env bash
# Build the native Original app separately. Never touch :app outputs or install on a device.
set -euo pipefail
cd "$(dirname "$0")/.."
rev=da2254ece4bca48703dc73f11642e89f1d1a6a32
native=ui-packs/original/native
out=build/original-native
test -f "$native/src/main/java/in/nishantapps/vesper/MainActivity.kt" || {
    echo "Missing Original native sources in $native" >&2
    exit 1
}
git cat-file -e "$rev^{commit}" || { echo "Fetch Vesper history through $rev first." >&2; exit 1; }
mkdir -p "$out"
# Serialize writes so another build cannot refresh sources during compilation.
if command -v flock >/dev/null; then
    exec 9>"$out/.build.lock"
    flock -n 9 || { echo "Original native build is already running." >&2; exit 1; }
fi
stage=$(mktemp -d "$out/stage.XXXXXXXX")
trap 'rm -rf -- "$stage"' EXIT
git archive "$rev" app gradle gradle.properties build.gradle.kts settings.gradle.kts CHANGELOG.md | tar -x -C "$stage"
# Complete source roots belong to Original. Removed files must not come back from Git.
base=src/main/java/in/nishantapps/vesper
for part in "$base/ui" "$base/MainActivity.kt" src/main/res src/test/java/in/nishantapps/vesper/ui src/androidTest; do
    if [[ "${1:-}" == --verify ]]; then
        diff -qr "$stage/app/$part" "$native/$part"
    fi
    rm -rf -- "$stage/app/$part"
done
cp -R "$native/src" "$stage/app/"
if [[ "${1:-}" == --verify ]]; then
    echo "Original UI, activity, resources and UI tests match $rev"
    shift
    if (( $# == 0 )); then exit 0; fi
fi
# Refresh only the private, generated source tree. Keep incremental build caches.
rm -rf -- "$out/app/src"
cp -R "$stage/." "$out/"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
if (( $# == 0 )) || [[ "$1" == -* ]]; then
    set -- :app:assembleDebug :app:testDebugUnitTest "$@"
fi
./gradlew -p "$out" "$@"
