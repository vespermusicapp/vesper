#!/usr/bin/env python3
"""Validate store-compatible metadata and actual generated screenshot files."""
import argparse
from pathlib import Path
import struct

ROOT = Path(__file__).resolve().parents[1]
METADATA = ROOT / "fastlane/metadata/android"
EXPECTED_SHOTS = ("01-library", "02-search", "03-settings", "04-integrations",
                  "06-playback", "07-equalizer", "08-sleep-timer", "09-haptics", "10-app-language")


def validate_metadata(code: int, root: Path = METADATA) -> None:
    for locale in sorted(root.iterdir()):
        if not locale.is_dir():
            continue
        for name, limit in (("title.txt", 30), ("short_description.txt", 80), ("full_description.txt", 4000)):
            text = (locale / name).read_text().strip()
            if not 0 < len(text) <= limit:
                raise ValueError(f"{locale.name}/{name}: must contain 1–{limit} characters")
        notes = (locale / "changelogs" / f"{code}.txt").read_text().strip()
        if not 0 < len(notes) <= 500:
            raise ValueError(f"{locale.name}: version code {code} changelog must contain 1–500 characters")


def png_size(path: Path) -> tuple[int, int]:
    with path.open("rb") as file:
        header = file.read(24)
    if len(header) != 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
        raise ValueError(f"Invalid PNG: {path}")
    return struct.unpack(">II", header[16:24])


def validate_screenshots(root: Path, locales: list[str]) -> None:
    for locale in locales:
        files = list((root / locale).rglob("*.png"))
        for name in EXPECTED_SHOTS:
            matches = [f for f in files if f.stem == name or f.stem.startswith(name + "_")]
            if len(matches) != 1:
                raise ValueError(f"{locale}: expected exactly one {name} screenshot")
            width, height = png_size(matches[0])
            if not 320 <= width <= 4096 or not 320 <= height <= 4096:
                raise ValueError(f"{matches[0]}: unsupported size {width}x{height}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--code", type=int)
    parser.add_argument("--screenshots", type=Path)
    parser.add_argument("--locales", default="en-US")
    args = parser.parse_args()
    try:
        if args.code is not None:
            validate_metadata(args.code)
        if args.screenshots:
            validate_screenshots(args.screenshots, args.locales.split(","))
        if args.code is None and not args.screenshots:
            parser.error("Specify --code or --screenshots")
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print("Fastlane metadata/screenshot checks passed.")


if __name__ == "__main__":
    main()
