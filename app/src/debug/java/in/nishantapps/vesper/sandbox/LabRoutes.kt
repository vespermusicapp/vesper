package `in`.nishantapps.vesper.sandbox

/** Reopening an existing destination unwinds to it instead of stacking duplicates. */
internal fun List<String>.openLabPage(page: String): List<String> {
    if (page in setOf("Home", "Library", "Search")) return listOf(page)
    val index = indexOf(page)
    return if (index < 0) this + page else take(index + 1)
}

internal fun List<String>.backInLab(): List<String> =
    if (size > 1) dropLast(1) else listOf("Player")
