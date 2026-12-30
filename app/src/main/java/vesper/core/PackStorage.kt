package vesper.core

/** Trusted host chooses the namespace; the extension never supplies a path or pack ID. */
interface PackStoragePort {
    fun snapshot(): Map<String, String>
    /** Accepted update, not necessarily synced to disk yet. */
    fun replace(values: Map<String, String>): Boolean
}

object PackStoragePolicy {
    private val keyPattern = Regex("[A-Za-z0-9_.-]{1,64}")
    const val MAX_KEYS = 64
    const val MAX_VALUE_BYTES = 4096
    const val MAX_TOTAL_BYTES = 32768
    fun validKey(key: String) = keyPattern.matches(key) && key != "." && key != ".."
    fun validValue(value: String) = value.length <= MAX_VALUE_BYTES &&
        value.encodeToByteArray().size <= MAX_VALUE_BYTES
    fun valid(values: Map<String, String>): Boolean =
        values.size <= MAX_KEYS && values.all { validKey(it.key) && validValue(it.value) } &&
            values.entries.sumOf { it.key.encodeToByteArray().size + it.value.encodeToByteArray().size } <= MAX_TOTAL_BYTES
    fun checked(values: Map<String, String>): Map<String, String> =
        values.toMap().also { require(valid(it)) }
}
