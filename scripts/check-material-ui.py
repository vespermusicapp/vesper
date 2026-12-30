#!/usr/bin/env python3
"""Source-only Material UI checks; does not invoke Gradle."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
project = root / "ui-packs/material"
sources = list((project / "src/main").rglob("*.kt"))
assert sources, "Material sources missing"
for path in sources:
    text = path.read_text()
    assert not re.search(r"(?m)^import\s+(?:`in`\.nishantapps\.vesper|vesper\.core|vesper\.original|vesper\.plugin)\b", text), path
build = (project / "build.gradle.kts").read_text()
assert 'applicationId = "app.vespermusic.material"' in build
assert 'implementation(' in build and 'in.nishantapps.vesper:vesper-sdk:' in build and "vesperSdkCoordinate" in build
assert not re.search(r'project\(|includeBuild\(|srcDir\(', build)
ns = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(project / "src/main/AndroidManifest.xml").getroot()
assert [p.get(ns + "name") for p in manifest.findall("uses-permission")] == [
    "in.nishantapps.vesper.permission.BIND_STANDALONE_UI"]
engine = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
assert any(p.get(ns + "name") == "app.vespermusic.material" for p in engine.find("queries").findall("package"))
protocol = (root / "vesper-sdk/src/main/kotlin/vesper/sdk/StandaloneUiProtocol.kt").read_text()
assert 'MATERIAL_PACKAGE = "app.vespermusic.material"' in protocol
service = (root / "app/src/main/java/in/nishantapps/vesper/sandbox/StandaloneUiService.kt").read_text()
assert "isOfficialUiPackage" in service and "checkSignatures" in service and "getPackagesForUid" in service
assert "SdkDocumentScreen" not in service and "SDK_DOCUMENT" not in service
all_source = "\n".join(path.read_text() for path in sources)
for feature in ("AlbumFlowerShape", "WaveSeekBar", "Palette.from", "dynamicLightColorScheme", "player.seekTo", "sdk.queue.page", "sdk.catalog.searchPage"):
    assert feature in all_source, feature
print(f"PASS: {len(sources)} Material Kotlin sources, standalone package, SDK-only IPC and local player/theme")
