package `in`.nishantapps.vesper.sandbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.ui.components.Cover
import kotlinx.coroutines.launch
import vesper.pack.Layout

@Composable
internal fun CollectionPage(page: String, style: Layout, m: RoomModel, query: String,
    edit: (String) -> Unit, managePacks: () -> Unit, play: (Record) -> Unit) {
    val scope = rememberCoroutineScope()
    val term = query.trim()
    val filters = listOf("Songs" to YouTubeKind.SONG, "Albums" to YouTubeKind.ALBUM,
        "Playlists" to YouTubeKind.PLAYLIST)
    var filter by rememberSaveable { mutableStateOf("Songs") }
    val kind = filters.first { it.first == filter }.second
    val matches = term == m.displayedSearchQuery && kind == m.displayedSearchKind
    val search = page == "Search"
    val home = page == "Home"
    LaunchedEffect(page) {
        if (home) {
            launch { m.refreshDailyMixes() }
            m.loadRemoteHome()
        }
    }
    LaunchedEffect(page, term, kind) {
        if (search && term.isNotEmpty()) {
            m.loadRemoteSearch(term, kind)
        }
    }
    val error = when {
        home -> m.remoteHomeError
        search && term.isNotEmpty() -> m.remoteSearchError
        else -> null
    }
    val busy = (home && m.remoteHomeLoading) || (search && term.isNotEmpty() && m.remoteSearchLoading)
    val sections = when {
        home -> style.home
        search -> if (term.isBlank()) listOf("Recent") else if (kind == YouTubeKind.SONG) listOf(filter, "On device") else listOf(filter)
        else -> style.library
    }
    val groups = sections.map { label ->
        val items = when (label) {
            "Recent" -> m.recentlyPlayedSongs
            "Mixes" -> m.dailyMixRecords
            "Discover" -> m.remoteHome + m.remoteHomeSections.flatMap { it.records }
            "Liked" -> m.records.filter { it.id in m.liked }
            "Downloads" -> m.downloadedRecords
            "Playlists" -> if (!search) m.nativePlaylistRecords else if (matches) m.remoteSearch else emptyList()
            "Device" -> m.deviceRecords
            "Songs", "Albums" -> if (matches) m.remoteSearch else emptyList()
            else -> (m.downloadedRecords + m.deviceRecords).filter {
                it.title.contains(term, true) || it.artist.contains(term, true)
            }
        }
        label to items.filter { !it.isDemo && it.remoteKind != YouTubeKind.ARTIST }.distinctBy { it.id }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(page, Modifier.weight(1f).padding(vertical = 10.dp), fontSize = 30.sp, fontWeight = FontWeight.Bold)
            if (home || page == "Library") TextButton(managePacks) {
                Text(androidx.compose.ui.res.stringResource(`in`.nishantapps.vesper.R.string.pack_heading))
            }
        }
        if (search) OutlinedTextField(query, edit, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Search " + filter.lowercase()) }, shape = RoundedCornerShape(style.cornerDp.dp))
        if (search) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { (label, _) ->
                FilterChip(selected = label == filter, onClick = { filter = label }, label = { Text(label) })
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val state = rememberLazyListState()
        var previous by rememberSaveable { mutableStateOf(term + filter) }
        LaunchedEffect(term, filter) {
            if (search && previous != term + filter) {
                state.scrollToItem(0)
                previous = term + filter
            }
        }
        LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 14.dp)) {
            if (error != null) item {
                TextButton(onClick = { scope.launch {
                    if (home) m.loadRemoteHome(true) else m.loadRemoteSearch(term, kind, true)
                } }) { Text("Could not load online music · Retry") }
            }
            if (!busy && groups.all { it.second.isEmpty() }) item {
                Text(when {
                    home -> "Nothing to show yet"
                    !search -> "Your likes, playlists and downloads will appear here."
                    term.isEmpty() -> "Enter a song or artist to search."
                    else -> "No matching results"
                })
            }
            groups.forEach { (label, records) ->
                if (records.isNotEmpty()) {
                    item { Text(label, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                    items(records.chunked(style.columns)) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { song ->
                                Box(Modifier.weight(1f).clickable { play(song) }) {
                                    val shape = RoundedCornerShape(style.cornerDp.dp)
                                    if (style.columns == 1) Row(verticalAlignment = Alignment.CenterVertically) {
                                        Cover(song, Modifier.size(60.dp).clip(shape))
                                        Spacer(Modifier.width(14.dp))
                                        Caption(song)
                                    } else Column {
                                        Cover(song, Modifier.fillMaxWidth().aspectRatio(1f).clip(shape))
                                        Spacer(Modifier.height(6.dp))
                                        Caption(song)
                                    }
                                }
                            }
                            if (row.size < style.columns) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (home && m.homeContinuation != null) item {
                TextButton({ m.loadMoreHome() }) { Text("More music") }
            }
            if (search && matches && term.isNotEmpty() && m.searchContinuation != null) item {
                TextButton({ m.loadMoreRemote() }) { Text("More results") }
            }
        }
    }
}

@Composable
private fun Caption(song: Record) {
    Column {
        Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(song.artist, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = LocalContentColor.current.copy(alpha = .7f))
    }
}
