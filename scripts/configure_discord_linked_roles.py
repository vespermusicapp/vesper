#!/usr/bin/env python3
"""Register Vesper's five Discord Linked Role fields. Run locally, never put bot credentials in the APK."""
import argparse
import json
import os
import urllib.error
import urllib.parse
import urllib.request

APP_ID = "1586045149371179050"
API = "https://discord.com/api/v10"
RECORDS = [
    {"type": 7, "key": "vesper_connected", "name": "Vesper connected", "description": "Opt-in Vesper connection (self-reported)"},
    {"type": 2, "key": "minutes_30d", "name": "Listening minutes (30 days)", "description": "Self-reported listening minutes on this device"},
    {"type": 2, "key": "plays_30d", "name": "Qualified plays (30 days)", "description": "Self-reported qualified plays on this device"},
    {"type": 2, "key": "unique_tracks_30d", "name": "Unique songs (30 days)", "description": "Self-reported unique songs on this device"},
    {"type": 2, "key": "active_days_30d", "name": "Active days (30 days)", "description": "Self-reported listening days on this device"},
]

def request(token, method, path, payload=None):
    data = None if payload is None else json.dumps(payload).encode()
    req = urllib.request.Request(API + path, data=data, method=method,
        headers={"Authorization": "Bot " + token, "Content-Type": "application/json", "User-Agent": "VesperMusic/LinkedRoles"})
    # Do not forward an administrator credential to redirected URLs.
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, *args, **kwargs):
            return None
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=15) as response:
        return json.load(response)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true", help="Register the fields using a bot token from the local environment")
    parser.add_argument("--verification-url", help="Public HTTPS page that opens Vesper; optional when applying")
    args = parser.parse_args()
    if args.verification_url:
        url = urllib.parse.urlparse(args.verification_url)
        if url.scheme != "https" or not url.hostname or url.username or url.password or url.fragment:
            parser.error("Verification URL must be a public HTTPS URL without credentials or fragments")
    print(json.dumps(RECORDS, indent=2))
    if not args.apply:
        print("Dry run only. No Discord changes made.")
        return
    token = os.environ.get("DISCORD_BOT_TOKEN")
    if not token:
        parser.error("Set DISCORD_BOT_TOKEN in your local environment; do not paste it into chat or the app.")
    path = f"/applications/{APP_ID}/role-connections/metadata"
    try:
        app = request(token, "GET", "/applications/@me")
        if str(app.get("id")) != APP_ID:
            raise SystemExit("This bot token does not belong to Vesper. No changes made.")
        old = request(token, "GET", path)
        unknown = {record["key"] for record in old} - {record["key"] for record in RECORDS}
        if unknown:
            raise SystemExit("Existing unrelated metadata found. Refusing to overwrite it.")
        result = request(token, "PUT", path, RECORDS)
        print(f"Registered {len(result)} Linked Role metadata fields.")
        if args.verification_url:
            updated = request(token, "PATCH", "/applications/@me", {"role_connections_verification_url": args.verification_url})
            if str(updated.get("id")) != APP_ID:
                raise SystemExit("Unexpected application ID in response.")
            print("Verification URL configured.")
    except urllib.error.HTTPError as exc:
        raise SystemExit(f"Discord API rejected setup (HTTP {exc.code}). Check the bot token and application configuration.") from None

if __name__ == "__main__":
    main()
