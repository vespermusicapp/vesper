#!/usr/bin/env bash
# Run from the Vesper repository. This target emits a native Compose pack only.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
b=build/original-compose
bash scripts/export-compose-api.sh "$@"
bash ui-packs/original/native/build.sh "$b/sdk-v2"
python3 scripts/check-compose-api.py
