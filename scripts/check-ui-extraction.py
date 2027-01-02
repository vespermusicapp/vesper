#!/usr/bin/env python3
"""Guard the boundaries of the isolated Original interface."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
host = root / "app/src/main/java/in/nishantapps/vesper"
pack = root / "ui-packs/original/sdk"
retired = (
    "HomeShowcase.kt", "AlbumScreen.kt", "SearchScreen.kt", "LibraryScreen.kt",
    "PlayerScreen.kt", "SettingsScreen.kt", "DownloadsManager.kt",
    "PlaylistScreens.kt", "AdaptiveRoom.kt", "PlayerOptionsMenu.kt",
)
errors = []
for source in host.rglob("*.kt"):
    if source.name in retired:
        errors.append(f"Retired full-screen file: {source.relative_to(root)}")
    if source.parent == host / "sandbox":
        text = source.read_text()
        if re.search(r"\b(?:originalContent|OriginalKt|ORIGINAL_SHA|ORIGINAL_REV)\b", text):
            errors.append(f"Privileged Original loader reference: {source.relative_to(root)}")
        if "InMemoryDexClassLoader" in text and source.name != "UiWorker.kt":
            errors.append(f"Pack DEX loader outside isolated worker: {source.relative_to(root)}")
if not pack.is_dir():
    errors.append("Initialize the Original submodule before checking its independence")
else:
    for source in (pack / "src/main").rglob("*.kt"):
        if re.search(r"(?m)^import\s+(?:android\.|androidx\.|\x60in\x60\.nishantapps\.vesper\.)", source.read_text()):
            errors.append(f"Android/host import in independent pack: {source.relative_to(root)}")
    build = (pack / "build.gradle.kts").read_text()
    if ('compileOnly(' not in build or 'in.nishantapps.vesper:vesper-sdk:' not in build or "vesperSdkCoordinate" not in build) or re.search(r"project\(\s*[\"']:app", build):
        errors.append("Original SDK must depend on the published SDK, not :app")
if errors:
    raise SystemExit("\n".join(errors))
print("PASS: Original SDK remains isolated. Verify the separate debug-only native pack with check-original-compose.py")
