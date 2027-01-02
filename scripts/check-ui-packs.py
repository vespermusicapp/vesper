#!/usr/bin/env python3
"""Source-only verification of isolated UI archive packaging and renderer ownership."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
for project, filename in [(root / "ui-packs/original/sdk", "OriginalSdk.vesperui"),
                          (root / "ui-packs/material", "Material.vesperui")]:
    sources = list((project / "src/main").rglob("*.kt"))
    assert sources, project
    assert not (project / "src/main/AndroidManifest.xml").exists()
    for source in sources:
        assert not re.search(r"(?m)^import\s+(?:android\.|androidx\.|vesper\.core|vesper\.sdk\.render|.in.\.nishantapps\.vesper)", source.read_text()), source
    build = (project / "build.gradle.kts").read_text()
    assert "compileOnly(" in build and "in.nishantapps.vesper:vesper-sdk:" in build
    assert "packUi" in build and "classes.dex" in build and filename in build
    assert "com.android.application" not in build and "applicationId" not in build
    assert not re.search(r"project\(|includeBuild\(", build)
    assert any("class Entry : UiExtension" in p.read_text() for p in sources)
    print(f"PASS: {project.relative_to(root)} builds {filename} via SDK only")
ns = "{http://schemas.android.com/apk/res/android}"
app = root / "app/src/main/java/in/nishantapps/vesper"
manifest = ET.parse(root / "app/src/main/AndroidManifest.xml").getroot()
services = manifest.find("application").findall("service")
worker = next(s for s in services if s.get(ns + "name") == ".sandbox.UiWorker")
assert worker.get(ns + "isolatedProcess") == "true" and worker.get(ns + "exported") == "false"
assert not any("StandaloneUiService" in s.get(ns + "name", "") for s in services)
assert not (app / "sandbox/StandaloneOriginalLauncher.kt").exists()
assert "launchSelectedStandaloneUi" not in (app / "MainActivity.kt").read_text()
assert not (root / "ui-packs/original/android").exists()
for file in (app / "sandbox").glob("*.kt"):
    assert "InMemoryDexClassLoader" not in file.read_text() or file.name == "UiWorker.kt", file
store = (app / "sandbox/PackStore.kt").read_text()
assert "ORIGINAL_SDK_SHA256" in store and "MATERIAL_SDK_SHA256" in store
assert "MessageDigest.getInstance" in store and "Cache hit:" in store and "noBackupFilesDir" in store
assert "verifiedDex(name, it)" in store and "verifiedDex(name, bytes)" in store
entry = (app / "sandbox/CoreEntry.kt").read_text()
assert "Request(initial!!, false)" in entry and 'putString("active", active)' in entry
assert "vesper.sdk.render.SdkDocumentScreen" in entry and "launchStandaloneUi" not in entry
renderer = root / "vesper-sdk/renderer/src/main/kotlin"
for file in renderer.rglob("*.kt"):
    assert not re.search(r"(?m)^import\s+.in.\.nishantapps\.vesper", file.read_text()), file
for name in ["SdkDocumentScreen.kt", "SdkRenderExtras.kt", "SdkVectorIcons.kt", "SdkArtworkEffects.kt", "SdkPackTheme.kt", "SdkShapes.kt"]:
    assert (renderer / "vesper/sdk/render" / name).is_file()
    assert not (app / "sandbox" / name).exists()
material = (root / "ui-packs/material/src/main/kotlin/vesper/plugin/MaterialScreens.kt").read_text()
for token in ("UiShape.SCALLOPED", "wavyTrack", "UiPalette.ARTWORK", "UiThemeMode", "palette = s.palette"):
    assert token in material, token
print("PASS: one APK, SDK-owned renderer, isolated DEX worker, digest-pinned archive cache")

# Appearance and audio must work without an installed native Original archive.
for source in (root / "ui-packs/material/src/main/kotlin/vesper/plugin/MaterialScreens.kt",
               root / "ui-packs/original/sdk/src/main/kotlin/vesper/plugin/OriginalScreens.kt"):
    body = source.read_text()
    for route in ("EQUALIZER", "PLAYER_LAYOUT", "MINI_PLAYER_LAYOUT", "BACKGROUND", "LYRICS_APPEARANCE"):
        assert not re.search(r"\bHostSurface\." + route + r"\b", body), (source, route)
    for control in ("settings-mini-layout", "settings-player-layout", "settings-lyric-size",
                    "settings-background", "settings-eq-band-", "settings-frequency-"):
        assert control in body, (source, control)
print("PASS: SDK appearance and EQ controls are pack-owned")
