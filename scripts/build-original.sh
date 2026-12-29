#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
sdk="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties)}"
cp=$(find "$cache/org.jetbrains.kotlin" "$cache/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm" "$cache/org.jetbrains/annotations" -name '*.jar' | grep -E '/kotlin-reflect/1.6.10/|/2.4.20/|/kotlinx-coroutines-core-jvm/1.8.0/|/annotations/' | sort | paste -sd:)
stdlib=$(find "$cache/org.jetbrains.kotlin/kotlin-stdlib/2.4.20" -name 'kotlin-stdlib-2.4.20.jar' | head -1)
host="$PWD/app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
javaClasses="$PWD/app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes"
plugin=$(find "$cache/org.jetbrains.kotlin/kotlin-compose-compiler-plugin-embeddable/2.4.20" -name '*.jar' | head -1)
if [[ -z "${ORIGINAL_CP:-}" ]]; then
    ./gradlew --offline --max-workers=2 -I scripts/original.gradle :app:originalCp
    ORIGINAL_CP=app/build/original.cp
fi
java -Xmx1400m -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -Xplugin="$plugin" -Xfriend-paths="$host" -cp "$host:$javaClasses:$(cat "$ORIGINAL_CP")" ui-packs/Original.kt -d "$tmp/original.jar"
"$sdk/build-tools/36.0.0/d8" --min-api 26 --lib "$sdk/platforms/android-37.0/android.jar" --classpath "$stdlib" --output "$tmp" "$tmp/original.jar"
mkdir -p ui-packs/dist
python3 - "$tmp/classes.dex" <<'PY'
import pathlib, sys, zipfile
with zipfile.ZipFile('ui-packs/dist/Original.vesperui','w') as z:
    z.writestr(zipfile.ZipInfo('classes.dex'), pathlib.Path(sys.argv[1]).read_bytes())
PY
sha256sum ui-packs/dist/Original.vesperui
