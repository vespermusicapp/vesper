package vesper.sdk

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.home.homeKey
import `in`.nishantapps.vesper.data.home.homeSections

@Composable
internal fun VesperSdkHome(
    model: RoomModel,
    topClearance: Dp,
    bottomClearance: Dp,
    content: @Composable (VesperData) -> Unit
) {
    LaunchedEffect(model, model.source, model.youtubeAccountRevision) {
        model.markStartupHomeDrawn()
        if (model.includesYouTube) {
            model.loadRemoteHome()
            model.loadRemoteExplore()
        }
    }

    val shelves by remember(model) {
        derivedStateOf {
            val sections = homeSections(model).associateBy { it.homeKey() }
            val preferences = model.homePreferences
            preferences.ordered(sections.keys.toList()).filterNot { it in preferences.hidden }
                .mapNotNull { id ->
                    val section = sections.getValue(id)
                    val items = section.records.filterNot { it.isDemo }.distinctBy { it.id }.map { record ->
                        VesperHomeItem(record.id, record.title, record.artist) { model.open(record) }
                    }
                    if (items.isEmpty()) null else VesperHomeShelf(id, section.title, section.subtitle, items)
                }
        }
    }
    val record = model.currentRecord?.takeUnless { it.isDemo }
    val track = record?.tracks?.getOrNull(model.trackIndex)
    val duration = model.duration.coerceAtLeast(0).toDouble()
    val position = model.position.coerceAtLeast(0).toDouble()
    val scope = rememberCoroutineScope()
    val session = remember(model) { model.openSdkSession(setOf(Capability.PLAYER_CONTROL)) }
    DisposableEffect(session) { onDispose { session.close() } }
    fun submit(command: Transport) {
        scope.launch { session.api.player.send(command) }
    }
    val playback = VesperPlayback(
        hasTrack = track != null,
        title = track?.title.orEmpty(),
        artist = track?.artist ?: record?.artist.orEmpty(),
        playing = model.playing,
        positionMs = position,
        durationMs = duration,
        progress = if (duration > 0) (position / duration).coerceIn(0.0, 1.0) else 0.0,
        toggle = { submit(Transport.TOGGLE) },
        previous = { submit(Transport.PREVIOUS) },
        next = { submit(Transport.NEXT) },
        seek = { fraction -> if (fraction.isFinite()) {
            scope.launch { session.api.player.seekTo((fraction.coerceIn(0.0, 1.0) * model.duration).toLong()) }
        } }
    )
    val home = VesperHomeData(shelves, model.remoteHomeLoading, model.remoteHomeError.orEmpty())

    Box(Modifier.fillMaxSize().padding(top = topClearance, bottom = bottomClearance)) {
        content(VesperData(home, playback))
    }
}
