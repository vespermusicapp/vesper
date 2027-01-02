#!/usr/bin/env bash
# Host-side only. The pack never invokes Gradle or reads the host output.
set -euo pipefail
cd "$(dirname "$0")/.."
b=build/original-compose
sdk="$b/sdk-v2"
mkdir -p "$sdk"
./gradlew -I scripts/compose-classpath.gradle :app:compileDebugJavaWithJavac :app:exportOriginalClasspath "$@"
cp "$b/compiler" "$b/plugin" "$sdk/"
python3 - <<'PY'
import os
from pathlib import Path
b = Path("build/original-compose")
root = Path.cwd()
paths = [Path(x).resolve() for x in (b/"cp").read_text().split(os.pathsep)]
external = [str(p) for p in paths if p.is_file() and not p.is_relative_to(root)]
(b/"sdk-v2/cp").write_text(os.pathsep.join(external))
PY
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$(cat "$b/compiler")" scripts/ExportComposeApi.java \
    "$(cat "$b/host")" app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes \
    "$sdk/compose-api.tmp"
mv "$sdk/compose-api.tmp" "$sdk/compose-api.jar"
bash vesper-sdk/compose-models/build.sh "$sdk"
