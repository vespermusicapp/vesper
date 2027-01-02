package `in`.nishantapps.vesper.sandbox

internal object OriginalComposeHost {
    val digest: String? = null
    // Entry arguments are the version 1 Compose session and update adapters.
    fun open(@Suppress("UNUSED_PARAMETER") archive: ByteArray): OriginalScreen =
        error("Native Original is unavailable in release builds")
}
