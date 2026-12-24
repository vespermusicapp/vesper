import struct
import tempfile
import unittest
from pathlib import Path
from check_fastlane_metadata import validate_metadata, validate_screenshots, png_size, EXPECTED_SHOTS


class FastlaneMetadataTests(unittest.TestCase):
    def test_metadata_rejects_missing_or_oversized_changelog(self):
        with tempfile.TemporaryDirectory() as directory:
            locale = Path(directory) / "en-US"
            (locale / "changelogs").mkdir(parents=True)
            for name in ("title.txt", "short_description.txt", "full_description.txt"):
                (locale / name).write_text("Fixture")
            with self.assertRaises(OSError):
                validate_metadata(6, Path(directory))
            notes = locale / "changelogs" / "6.txt"
            notes.write_text("a" * 501)
            with self.assertRaises(ValueError):
                validate_metadata(6, Path(directory))
            notes.write_text("Changes.")
            validate_metadata(6, Path(directory))

    def test_screenshots_require_each_named_png_with_valid_dimensions(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            folder = root / "en-US" / "images" / "phoneScreenshots"
            folder.mkdir(parents=True)
            with self.assertRaises(ValueError):
                validate_screenshots(root, ["en-US"])
            for name in EXPECTED_SHOTS:
                (folder / (name + ".png")).write_bytes(b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + struct.pack(">II", 1080, 1920))
            validate_screenshots(root, ["en-US"])
            (folder / "01-library.png").write_bytes(b"bad")
            with self.assertRaises(ValueError):
                png_size(folder / "01-library.png")


if __name__ == "__main__":
    unittest.main()
