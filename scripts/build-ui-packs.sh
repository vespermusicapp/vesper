#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
sdk="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties)}"
cp=$(find "$cache/org.jetbrains.kotlin" "$cache/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm" "$cache/org.jetbrains/annotations" -name '*.jar' | grep -E '/kotlin-reflect/1.6.10/|/2.4.20/|/kotlinx-coroutines-core-jvm/1.8.0/|/annotations/' | sort | paste -sd:)
stdlib=$(find "$cache/org.jetbrains.kotlin/kotlin-stdlib/2.4.20" -name 'kotlin-stdlib-2.4.20.jar' | head -1)
compiler=(java -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -language-version 2.2 -no-stdlib -no-reflect -jvm-target 1.8)
"${compiler[@]}" -cp "$stdlib" vesper-sdk/src/main/kotlin/vesper/pack/PackApi.kt -d "$tmp/api.jar"
mkdir -p ui-packs/dist
if (( $# == 0 )); then set -- Orbit Paper; fi
for name in "$@"; do
    [[ "$name" =~ ^[A-Za-z][A-Za-z0-9_]{0,47}$ && "$name" != Original ]] || exit 2
    "${compiler[@]}" -cp "$stdlib:$tmp/api.jar" "ui-packs/$name.kt" -d "$tmp/$name.jar"
    "$sdk/build-tools/36.0.0/d8" --min-api 30 --lib "$sdk/platforms/android-37.0/android.jar" --classpath "$tmp/api.jar" --classpath "$stdlib" --output "$tmp" "$tmp/$name.jar"
    python3 - "$tmp/classes.dex" "ui-packs/dist/$name.vesperui" <<'PY'
import pathlib, sys, zipfile
with zipfile.ZipFile(sys.argv[2], 'w') as z:
    z.writestr(zipfile.ZipInfo('classes.dex'), pathlib.Path(sys.argv[1]).read_bytes())
PY
    sha256sum "ui-packs/dist/$name.vesperui"
done
