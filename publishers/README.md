# Vesper community publisher registration

Publisher CLI for Node.js 20+. Run `node test.mjs` for disposable tests. No npm dependencies. No production keys included. Work outside source control in a private directory with encrypted storage. The PEM files are unencrypted and must stay private. Use separate keys for each role. Never use the Vesper app or Original signing key here.

## Developer

Replace alice with your lowercase GitHub login. The first command prints your public key.

    node keys.mjs generate developer.pem
    node keys.mjs request developer.pem alice request.json

Submit only request.json from your own GitHub account for maintainer review. To sign a finished archive, distribute its detached signature alongside it.

    node keys.mjs sign developer.pem alice MyUI.vesperui MyUI.sig.json

## Maintainer

Once, on an offline machine, generate a separate registry authority. Retain the printed public key as an independent trust anchor. Back up the private key securely.

    node keys.mjs generate registry.pem
    node keys.mjs init registry.pem v1.json

Check the authenticated GitHub author of the request and confirm the request file came from that account. Supply that independently observed login as the last argument. The CLI verifies a signature proving key possession. It cannot authenticate GitHub by itself. Run only your own trusted copy of the tool. Never execute contributor code on the signing machine.

    node keys.mjs approve registry.pem v1.json request.json v2.json alice

Publish the signed snapshot v2.json. Always advance from the latest authoritative snapshot, serialize approvals and keep a version history. To revoke, publish a newer snapshot.

    node keys.mjs revoke registry.pem v2.json alice v3.json

Revocation reserves the old account and key. Key rotation and account recovery are outside this prototype.

## Verify

Use your independently pinned registry public key and the highest trusted registry version seen so far. For example, with v2 as the latest trusted version, replace PUBLIC_KEY below.

    node keys.mjs verify PUBLIC_KEY v2.json MyUI.vesperui MyUI.sig.json 2

Success identifies the community signer only. No archive parsing, safety review, pack ID ownership, official privileges or native access is implied. The CLI reads the entire archive into memory. Use bounded local inputs.

## Android builds

Submit request.json via a GitHub pull request under publishers/requests/<login>.json. Maintainers verify authorship manually before approval. Keep registry.pem offline. After approval, save the signed snapshot as publishers/registry.json. Put the independently trusted base64 public key in publishers/root.pub and the minimum trusted registry version in publishers/min-version. Review those files separately from developer submissions. Protect those files and build scripts through maintainer review.

For each approved SDK release put its detached signature (including sha256) under publishers/releases/<login>-<release>.json. Check the actual archive using verify before accepting a submission. Remove revoked releases and advance min-version when replacing the snapshot. Build with Node on PATH. The Gradle build checks the registry and release signatures and embeds only approved publisher IDs and exact archive hashes. A missing configuration with no releases yields an empty community catalog. A bad signature fails the build.

Each Core build has a fixed allowlist. New releases and revocations take effect with a Core update. Users import the unchanged .vesperui through the pack picker. Core and the isolated worker hash the archive again. Community grants cover player read and control only. Registered publishers never gain the Original loader. The publisher-request workflow checks the proof and the PR author on GitHub. Maintainers still verify authorship and approve requests separately. There is no network registry service.

