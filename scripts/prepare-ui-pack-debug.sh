#!/usr/bin/env bash
# Opt-in: prepares two archives and ONE matching Core APK, never installs anything.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 scripts/check-ui-packs.py
bash scripts/build-ui-packs.sh Original Material -- "$@"
original=ui-packs/original/sdk/build/distributions/Original.vesperui
material=ui-packs/material/build/distributions/Material.vesperui
original_sha=$(sha256sum "$original" | cut -d ' ' -f 1)
material_sha=$(sha256sum "$material" | cut -d ' ' -f 1)
./gradlew :app:assembleDebug "-PvesperOriginalSdkSha256=$original_sha" "-PvesperMaterialSdkSha256=$material_sha" "$@"
echo "Only Core APK: app/build/outputs/apk/debug/app-debug.apk"
echo "UI archives: $original ; $material"
echo "Install Core once, copy archives to Downloads and select Import .vesperui in Vesper."
