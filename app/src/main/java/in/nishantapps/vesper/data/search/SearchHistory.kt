package `in`.nishantapps.vesper.data.search

import `in`.nishantapps.vesper.core.model.Record

internal fun updatedSearchHistory(old:List<String>,input:String):List<String> {
    val query=input.trim().take(200)
    if(query.isBlank())return old
    return (listOf(query)+old.filterNot { it.equals(query,true) }).take(12)
}

internal fun localSearchMatches(records:List<Record>,query:String):List<Record> {
    val words=query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if(words.isEmpty())return emptyList()
    return records.filter { record ->
        val text=record.title+" "+record.artist
        words.all { text.contains(it,ignoreCase=true) }
    }.distinctBy { it.id }
}

/** Typing is distinct from submitting, independent of keyboard focus. */
internal fun showsSearchSuggestions(input:String,submitted:String?):Boolean =
    input.isNotBlank() && input.trim()!=submitted
