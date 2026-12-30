#!/usr/bin/env python3
"""Source-only verification of the standalone Original rendering boundary."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
original = root / "ui-packs/original"
project = original / "android"
sources = list((project / "src/main").rglob("*.kt")) + list((original / "sdk/src/main").rglob("*.kt"))
assert sources, "Original sources missing"
for source in sources:
    body = source.read_text()
    assert not re.search(r"(?m)^import\s+(?:`in`\.nishantapps\.vesper|vesper\.core)\b", body), source
build = (project / "build.gradle.kts").read_text()
assert 'implementation(' in build and 'in.nishantapps.vesper:vesper-sdk:' in build and "vesperSdkCoordinate" in build
assert not re.search(r'project\(|includeBuild\(|vesper-core:', build), "Core build dependency"
ns = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(project / "src/main/AndroidManifest.xml").getroot()
assert [p.get(ns + "name") for p in manifest.findall("uses-permission")] == [
    "in.nishantapps.vesper.permission.BIND_STANDALONE_UI"]
engine = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
assert any(p.get(ns + "name") == "in.nishantapps.vesper.permission.BIND_STANDALONE_UI" and
    p.get(ns + "protectionLevel") == "signature" for p in engine.findall("permission"))
service = next(s for s in engine.find("application").findall("service") if s.get(ns + "name") == ".sandbox.StandaloneUiService")
assert service.get(ns + "permission") == "in.nishantapps.vesper.permission.BIND_STANDALONE_UI"
body = (root / "app/src/main/java/in/nishantapps/vesper/sandbox/StandaloneUiService.kt").read_text()
assert "SdkEndpoint" in body and "SdkDocumentScreen" not in body and "SDK_DOCUMENT" not in body
assert "checkSignatures" in body and "getPackagesForUid" in body
print(f"PASS: {len(sources)} Original Kotlin sources; no Core UI imports/build dependency; signature-only SDK IPC")
