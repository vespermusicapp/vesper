package `in`.nishantapps.vesper.sandbox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.Cover
import `in`.nishantapps.vesper.ui.player.QueueSongPicker
import `in`.nishantapps.vesper.ui.player.ReorderableQueueList
import vesper.pack.Layout

@Composable
internal fun MiniPlayer(m: RoomModel, style: Layout, expand: () -> Unit, queue: () -> Unit, inQueue: Boolean) {
    val record = m.currentRecord ?: return
    val track = record.tracks.getOrNull(m.trackIndex) ?: return
    val shape = RoundedCornerShape(style.cornerDp.dp)
    val accent = Color(style.accent)
    Surface(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
        shape = shape, shadowElevation = 4.dp,
        color = accent.copy(alpha = .13f).compositeOver(Color(style.background)),
        contentColor = Color(style.foreground)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(onClickLabel = "Open player", onClick = expand)
                    .padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(record.forQueueTrack(track), Modifier.size(42.dp).clip(shape))
                    Column(Modifier.padding(horizontal = 8.dp)) {
                        Text(track.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist ?: record.artist, fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                TextButton(m::toggle, contentPadding = PaddingValues(4.dp)) {
                    Text(if (m.playing) "Pause" else "Play")
                }
                TextButton(m::next, contentPadding = PaddingValues(4.dp)) { Text("Next") }
                TextButton(queue, contentPadding = PaddingValues(4.dp)) { Text(if (inQueue) "Close" else "Queue") }
            }
            LinearProgressIndicator(
                progress = { (m.position.toFloat() / m.duration.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp), color = accent,
                trackColor = Color(style.foreground).copy(alpha = .1f))
        }
    }
}

@Composable
internal fun DetailPage(m: RoomModel, style: Layout, back: () -> Unit, queue: () -> Unit) {
    val record = m.selected
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(back) { Text("Back") }
            TextButton(queue) { Text("Queue") }
        }
        if (record == null) {
            Text("Collection unavailable")
            return
        }
        key(record.id) {
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cover(record, Modifier.size(112.dp).clip(RoundedCornerShape(style.cornerDp.dp)))
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(record.title, fontSize = 23.sp, lineHeight = 27.sp,
                                fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(record.artist, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${record.tracks.size} tracks", fontSize = 12.sp)
                        }
                    }
                    when {
                        m.screen == Screen.LOADING -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        record.tracks.isEmpty() -> {
                            Text("No tracks available", Modifier.padding(vertical = 16.dp))
                            if (record.remoteKind != null) TextButton({ m.open(record) }) { Text("Retry") }
                        }
                        else -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ m.play(record) }) { Text("Play") }
                            TextButton({ m.play(record, shuffled = true) }) { Text("Shuffle") }
                            TextButton({ m.enqueueCollection(record, false) }) { Text("Add to queue") }
                            TextButton({ m.toggleLike(record) }) { Text(if (record.id in m.liked) "Liked" else "Like") }
                        }
                    }
                }
                itemsIndexed(record.tracks) { index, track ->
                    var menu by remember(track.id) { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable { m.play(record, index) }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text((index + 1).toString(), Modifier.width(34.dp), fontSize = 13.sp)
                            Column {
                                val current = m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id == track.id
                                Text(track.title, color = if (current) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist ?: record.artist, fontSize = 12.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Box {
                            TextButton({ menu = true }) { Text("•••") }
                            DropdownMenu(menu, { menu = false }) {
                                listOf("Play next" to true, "Add to queue" to false).forEach { (label, next) ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = {
                                        menu = false
                                        m.enqueueCollection(record.forQueueTrack(track), next)
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun QueuePage(m: RoomModel, style: Layout, back: () -> Unit) {
    val record = m.currentRecord
    val current = m.trackIndex
    val track = record?.tracks?.getOrNull(current)
    var adding by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val accent = Color(style.accent)
    // Existing swipe and drag rows use light ink on a dark canvas.
    val dark = darkColorScheme(primary = if (accent.luminance() < .32f) Color(0xffffc3a2) else accent)
    MaterialTheme(colorScheme = dark) {
        Surface(Modifier.fillMaxSize()) {
            if (adding) {
                BackHandler { adding = false }
                QueueSongPicker(m, track?.isRemoteTrack == true, onBack = { adding = false })
            } else Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(back) { Text("Back") }
                    Text("Up next", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    TextButton({ adding = true }, enabled = track != null) { Text("Add") }
                    TextButton({ clear = true }, enabled = record != null &&
                        (current < record.tracks.lastIndex || m.remoteQueueContinuation != null)) { Text("Clear") }
                }
                if (record == null || track == null) {
                    Text("Play a song to start a queue.", Modifier.padding(18.dp))
                } else {
                    Text("Drag to reorder · Swipe to remove", Modifier.padding(16.dp), fontSize = 13.sp)
                    ReorderableQueueList(m, record, record.tracks, current, Modifier.weight(1f))
                }
                if (clear) AlertDialog(onDismissRequest = { clear = false },
                    title = { Text("Clear upcoming songs?") },
                    confirmButton = { TextButton({ m.clearUpcomingQueue(); clear = false }) { Text("Clear") } },
                    dismissButton = { TextButton({ clear = false }) { Text("Cancel") } })
            }
        }
    }
}
