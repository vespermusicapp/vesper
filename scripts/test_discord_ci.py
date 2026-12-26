import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from discord_ci import deliver, multipart, payload, screenshot_files, workflow_failures, PNG_HEADER


class DiscordCiTests(unittest.TestCase):
    def test_mentions_are_disabled(self):
        self.assertEqual(payload("@everyone")["allowed_mentions"], {"parse": []})

    def test_multipart_payload_and_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "Vesper.apk"
            apk.write_bytes(b"fixture")
            body, content_type = multipart("Release", apk, "application/octet-stream")
            self.assertIn(b'filename="Vesper.apk"', body)
            self.assertIn(b"fixture", body)
            self.assertIn(b'"allowed_mentions": {"parse": []}', body)
            self.assertTrue(content_type.startswith("multipart/form-data; boundary="))

    @patch("discord_ci.post", side_effect=[413, 200])
    def test_attachment_limit_falls_back_to_link(self, post):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "Vesper.apk"
            path.write_bytes(b"fixture")
            self.assertTrue(deliver("unused", "Release", path, fallback="Download link"))
            self.assertEqual(post.call_args.args, ("unused", "Download link"))

    def test_screenshots_only_png_from_test_output(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            screenshots = root / "screenshots" / "en-US"
            screenshots.mkdir(parents=True)
            good = screenshots / "01-library.png"
            good.write_bytes(PNG_HEADER)
            (screenshots / "fake.png").write_bytes(b"not a png")
            (root / "failure-screen.png").write_bytes(PNG_HEADER)
            (root / "private.png").write_bytes(PNG_HEADER)
            self.assertEqual(set(screenshot_files(root)), {good, root / "failure-screen.png"})

    def test_failure_reports_all_failed_steps_not_logs(self):
        run = {"html_url": "https://github.com/example/actions/runs/1", "name": "CI", "conclusion": "failure"}
        jobs = [{"name": "Android", "conclusion": "failure",
                 "steps": [{"name": "Build", "conclusion": "failure"},
                           {"name": "Lint", "conclusion": "failure"},
                           {"name": "Checkout", "conclusion": "success"}]}]
        text = "\n".join(workflow_failures(run, jobs))
        self.assertIn("Build", text)
        self.assertIn("Lint", text)
        self.assertNotIn("Checkout", text)
        self.assertIn(run["html_url"], text)

    def test_metadata_only_fallback_when_jobs_missing(self):
        run = {"html_url": "https://github.com/example/actions/runs/1", "name": "CI", "conclusion": "failure"}
        self.assertEqual(len(workflow_failures(run, [])), 1)
