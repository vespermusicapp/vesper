#!/bin/bash
# Opt-in: build legacy packs in their separate repositories, never overwrite reviewed dist.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export ANDROID_HOME
./gradlew :vesper-sdk:publishToMavenLocal
if (( $# == 0 )); then set -- Orbit Paper; fi
for name in "$@"; do
    case "$name" in
        Orbit|Paper|Starter) path="ui-packs/${name,,}" ;;
        *) echo "Unknown pack: $name. Build custom packs in their own repo." >&2; exit 2 ;;
    esac
    "$path/gradlew" -p "$path" packUi
    sha256sum "$path/build/distributions/$name.vesperui"
done
