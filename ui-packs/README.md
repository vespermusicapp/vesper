# Independent Vesper UI repositories

Each pack has its own GitHub repository and a pinned Git submodule. Clone Core
with --recurse-submodules, or run git submodule update --init --recursive.

| Pack | Repository | Runtime |
| --- | --- | --- |
| Original | https://github.com/vespermusicapp/vesper-original | Standalone APK, SDK-only document archive development target |
| Material | https://github.com/vespermusicapp/vesper-material | Standalone APK |
| Orbit | https://github.com/vespermusicapp/vesper-orbit | Reviewed legacy .vesperui |
| Paper | https://github.com/vespermusicapp/vesper-paper | Reviewed legacy .vesperui |
| Starter | https://github.com/vespermusicapp/vesper-starter | Legacy .vesperui source and modern SDK starter |

All independent builds depend on the public [Kotlin SDK](https://github.com/vespermusicapp/vesper-sdk),
not the Core app. Its Maven-local coordinate is
in.nishantapps.vesper:vesper-sdk:0.4.0-SNAPSHOT; use
-PvesperSdkCoordinate=com.github.vespermusicapp:vesper-sdk:v0.4.0-alpha.1
for the JitPack source tag. JitPack's custom domain requires the DNS mapping
documented in the SDK repository.

Orbit and Paper's reviewed archives are pinned by exact repo commit and SHA-256.
Starter is an example, not implicitly trusted for installation. A new archive
requires explicit review and digest registration. No Core access or arbitrary
internet permissions are granted to UI pack code.
