# Independent Vesper UI repositories

All packs are .vesperui archives, not Android applications. Initialize the pinned
Git submodules with git submodule update --init --recursive.

| Pack | Repository | Runtime |
| --- | --- | --- |
| Original | https://github.com/vespermusicapp/vesper-original | Isolated document ABI 5 |
| Material | https://github.com/vespermusicapp/vesper-material | Isolated document ABI 5 |
| Orbit | https://github.com/vespermusicapp/vesper-orbit | Reviewed legacy archive |
| Paper | https://github.com/vespermusicapp/vesper-paper | Reviewed legacy archive |
| Starter | https://github.com/vespermusicapp/vesper-starter | Legacy / SDK example |

The packs compile against the public JVM SDK only. For local development use
in.nishantapps.vesper:vesper-sdk:0.4.0-SNAPSHOT from the current checkout.
The prior JitPack alpha.1 tag predates UI ABI 5. The trusted Android SDK renderer
lives in vesper-sdk/renderer, and packs do not import it.

Archive-only: bash scripts/build-ui-packs.sh Original Material -- --offline
Local test preparation: bash scripts/prepare-ui-pack-debug.sh --offline
The latter builds one matching Core debug APK and the two archive files, but
does not install anything. Import the archives inside Core. Its verified private
cache persists across restarts. Production downloads require immutable review
and exact digest registration.
