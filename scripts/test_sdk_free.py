import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

from check_sdk_free import verify


class SdkFreeTests(unittest.TestCase):
    def test_normal_apk_and_bundle_pass(self):
        with tempfile.TemporaryDirectory() as directory:
            for suffix, prefix in (("apk", ""), ("aab", "base/")):
                path = Path(directory) / f"normal.{suffix}"
                with ZipFile(path, "w") as archive:
                    archive.writestr(prefix + "classes.dex", b"fixture")
                    archive.writestr(prefix + "lib/arm64-v8a/libaudio.so", b"fixture")
                verify(path)

    def test_native_sdk_or_aar_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            for entry in ("lib/arm64-v8a/libdiscord_partner_sdk.so",
                          "base/lib/x86_64/libvesper_discord_presence.so",
                          "assets/discord_partner_sdk.aar"):
                path = Path(directory) / "bad.apk"
                with ZipFile(path, "w") as archive:
                    archive.writestr("classes.dex", b"fixture")
                    archive.writestr(entry, b"fixture")
                with self.assertRaises(ValueError):
                    verify(path)

    def test_empty_archive_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "empty.apk"
            with ZipFile(path, "w"):
                pass
            with self.assertRaises(ValueError):
                verify(path)
