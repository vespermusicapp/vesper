package `in`.nishantapps.vesper.sandbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.catalog.YouTubeKind
import `in`.nishantapps.vesper.ui.components.Cover
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vesper.pack.Layout

@Composable
internal fun CollectionPage(page: String, style: Layout, m: RoomModel, query: String,
    edit: (String) -> Unit, play: (Record) -> Unit) {
    val scope = rememberCoroutineScope()
    val term = query.trim()
    val search = page == "Search"
    val home = page == "Home"
    LaunchedEffect(page) {
        if (home) {
            launch { m.refreshDailyMixes() }
            m.loadRemoteHome()
        }
    }
    LaunchedEffect(page, term) {
        if (search && term.isNotEmpty()) {
            delay(350)
            m.loadRemoteSearch(term, YouTubeKind.SONG)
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
        search -> if (term.isBlank()) listOf("Recent") else listOf("Songs", "On device")
        else -> style.library
    }
    val groups = sections.map { label ->
        val items = when (label) {
            "Recent" -> m.recentlyPlayedSongs
            "Mixes" -> m.dailyMixRecords
            "Discover" -> m.remoteHome + m.remoteHomeSections.flatMap { it.records }
            "Liked" -> m.records.filter { it.id in m.liked }
            "Downloads" -> m.downloadedRecords
            "Playlists" -> m.nativePlaylistRecords
            "Device" -> m.deviceRecords
            "Songs" -> if (term == m.displayedSearchQuery) m.remoteSearch else emptyList()
            else -> (m.downloadedRecords + m.deviceRecords).filter {
                it.title.contains(term, true) || it.artist.contains(term, true)
            }
        }
        label to items.filter { !it.isDemo && it.remoteKind != YouTubeKind.ARTIST }.distinctBy { it.id }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Text(page, Modifier.padding(vertical = 10.dp), fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (search) OutlinedTextField(query, edit, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Search songs") }, shape = RoundedCornerShape(style.cornerDp.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val state = rememberLazyListState()
        LaunchedEffect(term) { if (search) state.scrollToItem(0) }
        LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 14.dp)) {
            if (error != null) item {
                TextButton(onClick = { scope.launch {
                    if (home) m.loadRemoteHome(true) else m.loadRemoteSearch(term, YouTubeKind.SONG, true)
                } }) { Text("Could not load online music · Retry") }
            }
            if (!busy && groups.all { it.second.isEmpty() }) item {
                Text(when {
                    home -> "Nothing to show yet"
                    !search -> "Your likes, playlists and downloads will appear here."
                    term.isEmpty() -> "Enter a song or artist to search."
                    else -> "No matching songs"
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
            if (search && term.isNotEmpty() && m.searchContinuation != null) item {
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
