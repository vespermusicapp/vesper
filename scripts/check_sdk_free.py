#!/usr/bin/env python3
"""Reject Discord native SDK binaries from ordinary APK/AAB artifacts."""
import argparse
from pathlib import Path
from zipfile import ZipFile, BadZipFile


def verify(path: Path) -> None:
    with ZipFile(path) as archive:
        entries = archive.namelist()
        if not any(name.endswith(".dex") for name in entries):
            raise ValueError(f"{path.name}: missing DEX payload")
        forbidden = [
            name for name in entries
            if (Path(name).name.lower().endswith(".so") and "discord" in Path(name).name.lower())
            or (Path(name).name.lower().endswith(".aar") and "discord" in Path(name).name.lower())
        ]
        if forbidden:
            raise ValueError(f"{path.name}: prohibited Discord SDK binary: {', '.join(forbidden)}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifacts", nargs="+", type=Path)
    args = parser.parse_args()
    for artifact in args.artifacts:
        try:
            verify(artifact)
        except (OSError, ValueError, BadZipFile) as error:
            parser.error(str(error))
        print(f"SDK-free artifact verified: {artifact.name}")


if __name__ == "__main__":
    main()
