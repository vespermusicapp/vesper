# Kotlin pack starter for SDK 2

Start from [Starter.kt](Starter.kt). The source implements ReactivePack and receives an immutable PackState. The host supplies Compose rendering and handles input. Pack code runs in a separate isolated worker. The developer API is included in the vesper-sdk JAR.

## Build from this checkout

Use JDK 21, Android platform 37.0, Build Tools 36.0.0 and the standard Gradle cache. Set ANDROID_HOME or sdk.dir in local.properties.

~~~sh
./gradlew :vesper-sdk:assemble :vesper-core:test
scripts/test-ui-layouts.sh
scripts/build-ui-packs.sh Starter
~~~

Copy Starter.kt to another name such as Aurora.kt in ui-packs. Keep the Kotlin entry name vesper.plugin.Entry. Run scripts/build-ui-packs.sh Aurora to generate ui-packs/dist/Aurora.vesperui. Each archive contains one classes.dex. The build script compiles the public API separately so the archive never bundles host classes. A separate JVM project can use compileOnly(files("libs/vesper-sdk.jar")) with the JAR from vesper-sdk/build/libs.

## Rendering rules

Return a single layout root per screen. Keep each required slot exactly once. Use split for responsive arrangements. See [the layout reference](../docs/isolated-ui-lab.md). The host validates the tree and provides native controls. Buffering, playing, readiness and track presence can affect the layout. Treat null activeDownloads as unavailable. Orbit demonstrates opt-in status and Paper uses the older two-flag API.

## Trust and installation

Local compilation does not authorize installation. Only reviewed, digest-pinned archives can load. The starter is a build and validation example. Do not add it to the privileged Original loader. The full media API in [SDK 2](../docs/core-sdk.md) is for trusted host integrations. The worker has no general RPC or direct Compose window access.
