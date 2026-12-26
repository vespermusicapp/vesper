#!/usr/bin/env python3
"""Send CI artifacts and failure summaries without exposing webhook credentials."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import time
import urllib.error
import urllib.request
import uuid

WEBHOOK = re.compile(r"https://discord\.com/api/webhooks/[0-9]+/[A-Za-z0-9_-]+")
PNG_HEADER = b"\x89PNG\r\n\x1a\n"
MAX_FILE = 25 * 1024 * 1024
BAD_OUTCOMES = {"failure", "timed_out", "action_required", "startup_failure"}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def payload(message):
    return {"content": message[:1900], "allowed_mentions": {"parse": []}}


def multipart(message, path, mime):
    boundary = uuid.uuid4().hex
    name = re.sub(r"[^A-Za-z0-9._-]", "_", path.name)
    head = (
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"payload_json\"\r\n"
        f"Content-Type: application/json\r\n\r\n{json.dumps(payload(message))}\r\n"
        f"--{boundary}\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"{name}\"\r\n"
        f"Content-Type: {mime}\r\n\r\n"
    ).encode()
    return head + path.read_bytes() + f"\r\n--{boundary}--\r\n".encode(), f"multipart/form-data; boundary={boundary}"


def post(url, message, path=None, mime="application/octet-stream"):
    if not WEBHOOK.fullmatch(url):
        raise ValueError("Invalid or missing Discord webhook secret")
    if path is None:
        body, content_type = json.dumps(payload(message)).encode(), "application/json"
    else:
        body, content_type = multipart(message, path, mime)
    req = urllib.request.Request(url + "?wait=true", body, {
        "Content-Type": content_type, "User-Agent": "VesperCI/1.0"
    }, method="POST")
    opener = urllib.request.build_opener(NoRedirect())
    for attempt in range(3):
        try:
            with opener.open(req, timeout=60) as response:
                return response.status
        except urllib.error.HTTPError as error:
            if error.code == 429 and attempt < 2:
                try:
                    delay = float(error.headers.get("Retry-After", "2"))
                except ValueError:
                    delay = 2
                time.sleep(min(max(delay, 1), 30))
                continue
            return error.code
        except (OSError, TimeoutError):
            return 0
    return 429


def deliver(url, message, path=None, mime="application/octet-stream", fallback=None):
    if path is not None and path.stat().st_size > MAX_FILE:
        status = 413
    else:
        status = post(url, message, path, mime)
    if status in (200, 204):
        return True
    if path is not None and status in (400, 413) and fallback:
        status = post(url, fallback)
        if status in (200, 204):
            return True
    print(f"Discord notification failed (HTTP {status or 'network error'}).")
    return False


def screenshot_files(root):
    root = root.resolve()
    shots = list((root / "screenshots").rglob("*.png"))
    shots.append(root / "failure-screen.png")
    for path in sorted(set(shots)):
        if path.is_symlink() or not path.is_file() or not path.resolve().is_relative_to(root):
            continue
        with path.open("rb") as stream:
            if stream.read(8) == PNG_HEADER:
                yield path


def workflow_failures(run, jobs):
    link = run["html_url"]
    name = run["name"]
    report = []
    for job in jobs:
        failed_steps = [step["name"] for step in job.get("steps", [])
                        if step.get("conclusion") in BAD_OUTCOMES]
        if job.get("conclusion") not in BAD_OUTCOMES and not failed_steps:
            continue
        header = f"Vesper CI: {name} — {job['name']} ({job.get('conclusion')})\n{job.get('html_url', link)}"
        # Step names only: raw logs can contain secrets or private data.
        current = header
        for step in failed_steps:
            line = "\n• " + step[:220]
            if len(current) + len(line) > 1800:
                report.append(current)
                current = header
            current += line
        report.append(current)
    if not report and run.get("conclusion") in BAD_OUTCOMES:
        report.append(f"Vesper CI: {name} — {run['conclusion']}\n{link}")
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="kind", required=True)
    release = sub.add_parser("release")
    release.add_argument("--apk", type=Path, required=True)
    release.add_argument("--link", required=True)
    release.add_argument("--label", required=True)
    shots = sub.add_parser("screenshots")
    shots.add_argument("--root", type=Path, default=Path("fastlane/test_output"))
    shots.add_argument("--link", required=True)
    shots.add_argument("--label", required=True)
    sub.add_parser("failures")
    args = parser.parse_args()
    url = os.environ.get("DISCORD_WEBHOOK", "")
    if not url:
        print("Discord webhook secret not configured; skipping delivery.")
        return
    if not WEBHOOK.fullmatch(url):
        parser.error("Invalid Discord webhook secret")
    if args.kind == "release":
        msg = f"Vesper • {args.label}\n{args.link}"
        ok = deliver(url, msg, args.apk, fallback=f"{msg}\nAPK exceeds the Discord attachment limit. Download it from the link.")
    elif args.kind == "screenshots":
        ok = True
        for path in screenshot_files(args.root):
            label = path.relative_to(args.root).as_posix()
            msg = f"Vesper • {args.label}\n{label}\n{args.link}"
            ok = deliver(url, msg, path, "image/png", fallback=msg + "\nScreenshot available in the workflow artifact.") and ok
    else:
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
        run = event["workflow_run"]
        repo = os.environ["GITHUB_REPOSITORY"]
        endpoint = f"repos/{repo}/actions/runs/{int(run['id'])}/attempts/{int(run['run_attempt'])}/jobs?per_page=100"
        try:
            data = subprocess.run(["gh", "api", "--paginate", "--slurp", endpoint],
                                  capture_output=True, check=True, text=True)
            jobs = [job for page in json.loads(data.stdout) for job in page["jobs"]]
        except (OSError, subprocess.SubprocessError, ValueError, KeyError):
            print("Job details unavailable; sending workflow summary instead.")
            jobs = []
        ok = True
        for report in workflow_failures(run, jobs):
            ok = deliver(url, report) and ok
    if not ok:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
