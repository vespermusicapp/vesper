import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Extensions remain experimental; only an explicitly opted-in debug build can run them.
// Keep the experimental Google Cast SDK out of every ordinary and release build.
val googleCastExperimental = providers.gradleProperty("vesperGoogleCastExperimental").orNull == "true"
// Verify signed publisher metadata before embedding the archive allowlist.
val publishersDir = rootProject.file("publishers")
val publisherReleases = fileTree(publishersDir.resolve("releases")) { include("*.json") }.files.sortedBy { it.name }
val publisherPins = if (publisherReleases.isEmpty()) "" else {
    val authority = publishersDir.resolve("root.pub").readText().trim()
    val minimum = publishersDir.resolve("min-version").readText().trim()
    val snapshot = publishersDir.resolve("registry.json")
    val pins = providers.exec {
        commandLine("node", publishersDir.resolve("keys.mjs"), "catalog", authority, snapshot, minimum)
        args(publisherReleases.map { it.absolutePath })
    }.standardOutput.asText.get().trim()
    require(pins.split(",").size == publisherReleases.size &&
        pins.split(",").all { it.matches(Regex("[a-z0-9-]{1,39}=[a-f0-9]{64}")) })
    pins
}
// Local development only: pin the separately built SDK pack by its whole-archive digest.
val localMaterialSdkDigest = providers.gradleProperty("vesperMaterialSdkSha256").orNull.orEmpty()
require(localMaterialSdkDigest.isEmpty() || localMaterialSdkDigest.matches(Regex("[0-9a-f]{64}"))) {
    "vesperMaterialSdkSha256 must be a lowercase SHA-256 digest"
}
val localOriginalSdkDigest = providers.gradleProperty("vesperOriginalSdkSha256").orNull.orEmpty()
require(localOriginalSdkDigest.isEmpty() || localOriginalSdkDigest.matches(Regex("[0-9a-f]{64}"))) {
    "vesperOriginalSdkSha256 must be a lowercase SHA-256 digest"
}
require(localOriginalSdkDigest.isEmpty() || localOriginalSdkDigest != localMaterialSdkDigest) {
    "Original and Material must have different archive digests"
}

val extensionsEnabled = providers.gradleProperty("vesperExtensions").orNull == "true"
val sdkHomeDirectory = if (extensionsEnabled) providers.gradleProperty("vesperSdkHomeDir").orNull else null
// Proprietary SDK is deliberately absent from ordinary builds and all releases.
// A local.properties configuration is only read when explicitly requested.
val discordLocalSetting = providers.gradleProperty("vesperDiscordLocal").orNull
val discordLocal = discordLocalSetting == "true"
val discordForceDisabled = discordLocalSetting == "false"
val discordProperties = Properties().apply {
    if (discordLocal) {
        val localConfig = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull
        if (localConfig != null) load(localConfig.reader())
    }
}
val discordSdkPath = if (discordForceDisabled) null else (providers.gradleProperty("vesperDiscordSdk").orNull
    ?: discordProperties.getProperty("vesperDiscordSdk"))
val discordAppId = if (discordForceDisabled) null else (providers.gradleProperty("vesperDiscordAppId").orNull
    ?: discordProperties.getProperty("vesperDiscordAppId"))
val discordEnabled = discordLocal || discordSdkPath != null || discordAppId != null
val discordAar = discordSdkPath?.let { rootProject.file(it) }
if (discordEnabled) {
    require(discordAar?.isFile == true && discordAar.extension == "aar") {
        "Provide the official Discord Social SDK Android AAR via -PvesperDiscordSdk."
    }
    require(discordAppId?.matches(Regex("[1-9][0-9]{16,19}")) == true && discordAppId.toULongOrNull() != null) {
        "Provide Vesper's Discord application ID via -PvesperDiscordAppId."
    }
}
if (googleCastExperimental) {
    require(!discordEnabled && providers.gradleProperty("vesperCacheCheck").orNull != "true") {
        "The experimental Google Cast source set must be tested in isolation."
    }
}
// Compile the pack's search and routing model only for its existing JVM tests.
val originalTestModel = tasks.register<Sync>("originalTestModel") {
    from(rootProject.file("ui-packs/original/native/src/main/java/in/nishantapps/vesper/ui/settings")) {
        include("SettingsCategory.kt")
    }
    into(layout.buildDirectory.dir("generated/originalTestModel"))
}
tasks.matching { it.name.endsWith("UnitTestKotlin") }.configureEach { dependsOn(originalTestModel) }

android {
    sourceSets.getByName("main").kotlin.srcDir(rootProject.file("vesper-sdk/compose-models/src/main/kotlin"))
    sourceSets.getByName("test").kotlin.srcDir(layout.buildDirectory.dir("generated/originalTestModel").get().asFile)
    sourceSets.getByName("main").kotlin.srcDir(if (googleCastExperimental) "src/castExperimental/kotlin" else "src/castStub/kotlin")
    if (googleCastExperimental) {
        sourceSets.getByName("debug").manifest.srcFile("src/castExperimental/AndroidManifest.xml")
    }
    if (discordEnabled) {
        buildFeatures.prefab = true
        externalNativeBuild.cmake {
            path = file("src/discord/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
        // Only local debug builds may use the SDK pending licensing and usage approval.
        sourceSets.getByName("debug").manifest.srcFile("src/discord/AndroidManifest.xml")
    }
    sourceSets.getByName("main").kotlin.srcDir(sdkHomeDirectory ?: "src/stockSdkHome/kotlin")
    if (!discordEnabled && providers.gradleProperty("vesperCacheCheck").orNull == "true") {
        sourceSets.getByName("debug").manifest.srcFile("src/cachecheck/AndroidManifest.xml")
    }
    namespace = "in.nishantapps.vesper"
    compileSdk = 37
    defaultConfig {
        applicationId = "in.nishantapps.vesper"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.2.5.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Authorized FLAC playback is enabled in every build; runtime checks still apply.
        buildConfigField("boolean", "AUTHORIZED_FLAC_ENABLED", "true")
        buildConfigField("boolean", "VESPER_EXTENSIONS_ENABLED", "false")
        buildConfigField("boolean", "VESPER_SDK_HOME", "false")
        buildConfigField("String", "COMMUNITY_PINS", "\"$publisherPins\"")
        buildConfigField("String", "ORIGINAL_SDK_SHA256", "\"\"")
        buildConfigField("String", "MATERIAL_SDK_SHA256", "\"\"")
        buildConfigField("boolean", "DISCORD_PRESENCE_AVAILABLE", discordEnabled.toString())
        buildConfigField("String", "DISCORD_APPLICATION_ID", "\"${discordAppId.orEmpty()}\"")
        if (discordEnabled) {
            manifestPlaceholders["discordApplicationId"] = requireNotNull(discordAppId)
            ndk.abiFilters.addAll(listOf("arm64-v8a", "x86_64"))
            externalNativeBuild.cmake.arguments.add("-DANDROID_STL=c++_shared")
        }
    }
    buildTypes {
        debug {
            buildConfigField("String", "ORIGINAL_SDK_SHA256", "\"$localOriginalSdkDigest\"")
            buildConfigField("String", "MATERIAL_SDK_SHA256", "\"$localMaterialSdkDigest\"")
            buildConfigField("boolean", "VESPER_EXTENSIONS_ENABLED", extensionsEnabled.toString())
            buildConfigField("boolean", "VESPER_SDK_HOME", (sdkHomeDirectory != null).toString())
            // Explicit test-only install: never replace the ordinary app.
            if (providers.gradleProperty("vesperCacheCheck").orNull == "true") {
                applicationIdSuffix = ".cachecheck"
                versionNameSuffix = "-cachecheck"
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    lint {
        // Crowdin locales are intentionally partial; Android falls back to English.
        // Keep reporting missing strings, while all other lint errors remain fatal.
        lintConfig = file("lint.xml")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
// Android Lint resolves its own tool classpath, independently of the root
// buildscript. Keep its transitive libraries patched too (Dependabot #1, #2,
// #5, #6, #7 and #9). Match only tooling, never the packaged Android runtime.
configurations.matching { it.name == "androidLintTool" }.configureEach {
    resolutionStrategy.force(
        "com.google.guava:guava:33.7.2-jre",
        "org.bouncycastle:bcprov-jdk18on:1.85",
        "org.bouncycastle:bcpkix-jdk18on:1.85",
        "org.bouncycastle:bcutil-jdk18on:1.85",
        "org.apache.commons:commons-lang3:3.18.0",
        "org.apache.httpcomponents:httpclient:4.5.14"
    )
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { variant ->
    if (discordEnabled || googleCastExperimental) variant.enable = false
}
dependencies {
    // The host implementation now lives directly in app; SDK remains a public module.
    implementation(project(":vesper-sdk"))
    implementation(project(":vesper-renderer"))
    if (discordEnabled) {
        implementation(files(requireNotNull(discordAar)))
        implementation("androidx.browser:browser:1.8.0")
    }
    constraints {
        implementation("com.google.guava:guava:33.7.2-android") {
            because("CVE-2026-102554")
        }
    }
    implementation("com.github.MetrolistGroup.innertubex:innertubex:v0.13.2")
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    // Session challenge bridge (WebMessageListener + document-start scripts).
    implementation(libs.androidx.webkit)
    // Isolated JavaScript execution for native extensions (no WebView UI).
    implementation("androidx.javascriptengine:javascriptengine:1.1.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")
    implementation("androidx.startup:startup-runtime:1.2.0")
    // WebView message listener + document-start script, needed by the Monochrome challenge host.
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    if (googleCastExperimental) implementation("com.google.android.gms:play-services-cast-framework:23.0.0")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("org.brotli:dec:0.1.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("tools.fastlane:screengrab:2.1.1")
    androidTestImplementation("junit:junit:4.13.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260719")
}


// Share the canonical release notes between GitHub releases and the offline UI.
abstract class BundleReleaseNotes : DefaultTask() {
    @get:InputFile
    abstract val changelog: RegularFileProperty
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty
    @TaskAction
    fun bundle() {
        val dir=outputDir.get().asFile
        dir.mkdirs()
        changelog.get().asFile.copyTo(dir.resolve("CHANGELOG.md"),overwrite=true)
    }
}
val bundleReleaseNotes=tasks.register<BundleReleaseNotes>("bundleReleaseNotes") {
    changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
    outputDir.set(layout.buildDirectory.dir("generated/releaseNotes/assets"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(bundleReleaseNotes,BundleReleaseNotes::outputDir)
}
