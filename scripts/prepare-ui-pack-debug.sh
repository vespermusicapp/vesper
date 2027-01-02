#!/usr/bin/env bash
# Opt-in: prepares two archives and ONE matching Core APK, never installs anything.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 scripts/check-ui-packs.py
bash scripts/build-ui-packs.sh Original Material -- "$@"
original=ui-packs/original/native/build/distributions/Original.vesperui
material=ui-packs/material/build/distributions/Material.vesperui
# Never silently authorize a changed native pack. Review and pin its digest explicitly.
grep -Fq "$(sha256sum "$original" | cut -d ' ' -f 1)" app/src/debug/java/in/nishantapps/vesper/sandbox/OriginalComposeHost.kt || {
    echo "Original differs from the reviewed debug pin. Inspect the build before authorizing it." >&2
    exit 1
}
material_sha=$(sha256sum "$material" | cut -d ' ' -f 1)
./gradlew :app:assembleDebug "-PvesperMaterialSdkSha256=$material_sha" "$@"
python3 scripts/check-original-compose.py
echo "Only Core APK: app/build/outputs/apk/debug/app-debug.apk"
echo "UI archives: $original ; $material"
echo "Install Core once, copy archives to Downloads and select Import .vesperui in Vesper."
