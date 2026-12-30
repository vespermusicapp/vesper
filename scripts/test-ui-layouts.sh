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
src=app/src/main/java/in/nishantapps/vesper/sandbox
sed 's/^package vesper.plugin/package orbit/' ui-packs/orbit/src/main/kotlin/vesper/plugin/Entry.kt > "$tmp/Orbit.kt"
sed 's/^package vesper.plugin/package paper/' ui-packs/paper/src/main/kotlin/vesper/plugin/Entry.kt > "$tmp/Paper.kt"
sed "s/^package vesper.plugin/package starter/" ui-packs/starter/src/main/kotlin/vesper/plugin/Entry.kt > "$tmp/Starter.kt"
"${compiler[@]}" -cp "$stdlib" vesper-sdk/src/main/kotlin/vesper/pack/PackApi.kt "$src/TreeCodec.kt" "$tmp/Orbit.kt" "$tmp/Paper.kt" "$tmp/Starter.kt" ui-packs/VerifyLayouts.kt -d "$tmp/tests.jar"
java -cp "$tmp/tests.jar:$stdlib" vesper.pack.VerifyLayoutsKt
