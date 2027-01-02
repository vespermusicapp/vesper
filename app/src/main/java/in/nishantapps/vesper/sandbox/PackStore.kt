package `in`.nishantapps.vesper.sandbox

import android.content.Context
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import vesper.core.UiArchive
import vesper.sdk.Capability
import javax.net.ssl.HttpsURLConnection

private val packDownloadUrls = mapOf(
    "Orbit" to "https://raw.githubusercontent.com/vespermusicapp/vesper-orbit/2a7d354ac9037409ba270d25aa4025f1b2df154c/dist/Orbit.vesperui",
    "Paper" to "https://raw.githubusercontent.com/vespermusicapp/vesper-paper/421f5ae0315d610b02a86be73382d880ff22681c/dist/Paper.vesperui"
)
internal const val NATIVE_ORIGINAL = "OriginalCompose"
internal const val LOCAL_ORIGINAL_SDK = "OriginalSdk"
internal const val LOCAL_MATERIAL_SDK = "Material"
private val nativeCatalog = OriginalComposeHost.digest?.let { mapOf(NATIVE_ORIGINAL to it) }.orEmpty()
// Catalog names are generated here. No pack-supplied string selects a privileged loader.
private val communityDigests = `in`.nishantapps.vesper.BuildConfig.COMMUNITY_PINS
    .split(',').filter { it.isNotEmpty() }.associate { pin ->
        val digest = pin.substringAfter('=')
        "community-" + digest to digest
    }
internal val publisherIds = `in`.nishantapps.vesper.BuildConfig.COMMUNITY_PINS
    .split(',').filter { it.isNotEmpty() }.associate { pin ->
        "community-" + pin.substringAfter('=') to pin.substringBefore('=')
    }
internal val localSdkNames = nativeCatalog.keys + setOf(LOCAL_MATERIAL_SDK, LOCAL_ORIGINAL_SDK) + communityDigests.keys
private val localOriginalDigest = `in`.nishantapps.vesper.BuildConfig.ORIGINAL_SDK_SHA256
    .takeIf { `in`.nishantapps.vesper.BuildConfig.DEBUG && it.matches(Regex("[0-9a-f]{64}")) }
private val localMaterialDigest = `in`.nishantapps.vesper.BuildConfig.MATERIAL_SDK_SHA256
    .takeIf { `in`.nishantapps.vesper.BuildConfig.DEBUG && it.matches(Regex("[0-9a-f]{64}")) }
private val localDigests = mapOf(LOCAL_ORIGINAL_SDK to localOriginalDigest, LOCAL_MATERIAL_SDK to localMaterialDigest)
    .mapNotNull { (name, digest) -> digest?.let { name to it } }.toMap()
internal val catalog = communityDigests + localDigests + nativeCatalog + mapOf(
    "Orbit" to "16e3a327705e0be56801a481a5d658d938bc86c0ec20ba653c7d2ee178aa59a6",
    "Paper" to "731980ecef55b4960dad0c23fa4d17816eac07dcdda1b9fd397f927f75af146c"
)

// Only names in BOTH this registry and the digest-pinned catalog may use the new ABI.
// Populate after a reviewed SDK UI artifact is built and its exact digest is pinned.
internal val sdkPackGrants: Map<String, Set<Capability>> = localDigests.values.associateWith {
    setOf(
        Capability.PLAYER_READ, Capability.PLAYER_CONTROL, Capability.QUEUE_READ, Capability.QUEUE_EDIT,
        Capability.DISCOVERY_READ, Capability.SEARCH_ONLINE, Capability.LIBRARY_READ, Capability.LIBRARY_EDIT,
        Capability.DOWNLOAD_READ, Capability.DOWNLOAD_CONTROL, Capability.LYRICS_READ, Capability.VIDEO_READ,
        Capability.VIDEO_CONTROL, Capability.ACCOUNT_STATUS, Capability.SETTINGS_READ, Capability.SETTINGS_EDIT,
        Capability.AUDIO_SETTINGS_READ, Capability.AUDIO_SETTINGS_EDIT, Capability.ARTWORK_READ,
        Capability.HOST_UI, Capability.HOST_ADVANCED_UI, Capability.PACK_STORAGE_READ, Capability.PACK_STORAGE_WRITE
    )
} + communityDigests.values.associateWith {
    setOf(Capability.PLAYER_READ, Capability.PLAYER_CONTROL)
}
// Registry keys are reviewed SHA-256 digests, never mutable pack names.
internal val sdkUiPacks: Set<String> = (localDigests.keys + communityDigests.keys).filter { name -> catalog.getValue(name) in sdkPackGrants }.toSet()

private fun archiveLimit(name: String) =
    if (name in sdkUiPacks || name in nativeCatalog) UiArchive.ARCHIVE_BYTES else UiArchive.LEGACY_BYTES

// Authenticate the whole archive before interpreting entries. Legacy archives remain dex-only.
internal fun verifiedPack(name: String, archive: ByteArray): UiArchive.Content {
    require(archive.size in 1..archiveLimit(name))
    val hash = MessageDigest.getInstance("SHA-256").digest(archive).joinToString("") { "%02x".format(it) }
    require(catalog.getValue(name) == hash)
    return UiArchive.parse(archive, modern = name in sdkUiPacks || name in nativeCatalog)
}
internal fun verifiedDex(name: String, archive: ByteArray): ByteArray = verifiedPack(name, archive).dex

internal fun readSdkArchive(input: InputStream): ByteArray = UiArchive.read(input, UiArchive.ARCHIVE_BYTES)

internal fun packFile(context: Context, name: String): File {
    require(name in catalog)
    return File(context.noBackupFilesDir, "pack-$name.vesperui")
}

internal fun readPack(context: Context, name: String): ByteArray =
    packFile(context, name).inputStream().use { UiArchive.read(it, archiveLimit(name)) }.also { verifiedDex(name, it) }

internal fun importPack(context: Context, uri: android.net.Uri): String {
    require(uri.scheme == "content")
    val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { UiArchive.read(it, UiArchive.ARCHIVE_BYTES) }
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    val name = catalog.filterValues { it == hash }.keys.singleOrNull()
    return requireNotNull(name).also { install(context, it, bytes) }
}

internal fun loadPack(context: Context, name: String, allowDownload: Boolean): ByteArray {
    require(name in catalog)
    if (!allowDownload || name in localSdkNames) {
        return readPack(context, name).also { android.util.Log.i("VesperPacks", "Cache hit: $name") }
    }
    runCatching { readPack(context, name) }.getOrNull()?.let {
        android.util.Log.i("VesperPacks", "Cache hit: $name")
        return it
    }
    val url = packDownloadUrls.getValue(name)
    val connection = URL(url).openConnection() as HttpsURLConnection
    val bytes = try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        check(connection.responseCode == 200)
        connection.inputStream.use { UiArchive.read(it, archiveLimit(name)) }
    } finally {
        connection.disconnect()
    }
    install(context, name, bytes)
    return bytes
}

private fun install(context: Context, name: String, bytes: ByteArray) {
    verifiedDex(name, bytes)
    val target = packFile(context, name)
    val temp = File.createTempFile("pack-", ".tmp", context.noBackupFilesDir)
    try {
        temp.outputStream().use { it.write(bytes); it.fd.sync() }
        check(temp.renameTo(target))
    } finally {
        temp.delete()
    }
}
