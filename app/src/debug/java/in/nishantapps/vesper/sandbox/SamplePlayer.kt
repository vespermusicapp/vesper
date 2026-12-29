package `in`.nishantapps.vesper.sandbox

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import vesper.pack.Layout
import kotlin.math.sin

internal data class NowPlaying(val name: String, val style: Layout, val title: String,
    val artist: String, val playing: Boolean, val enabled: Boolean)

@Composable
internal fun SamplePlayer(track: NowPlaying, player: Player?, action: (Player.() -> Unit) -> Unit) {
    val style = track.style
    val fg = Color(style.foreground)
    val accent = Color(style.accent)
    Column(Modifier.fillMaxSize().background(Color(style.background)).verticalScroll(rememberScrollState())
        .padding(26.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = if (style.centered) Alignment.CenterHorizontally else Alignment.Start) {
        for (row in style.rows) when (row) {
            "title" -> Text(track.title, color = fg, fontSize = style.titleSp.sp,
                lineHeight = (style.titleSp + 4).sp, fontWeight = FontWeight.Bold, maxLines = 3)
            "artist" -> Text(track.artist, color = fg.copy(alpha = .72f), fontSize = 16.sp)
            "vinyl" -> Canvas(Modifier.size(204.dp)) {
                drawCircle(Color(0xff242434))
                for (i in 1..17) drawCircle(accent.copy(alpha = .17f), size.width * i / 36,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                drawCircle(accent, size.width * .19f)
                drawCircle(fg, size.width * .026f)
            }
            "bars" -> Canvas(Modifier.fillMaxWidth().height(144.dp)) {
                repeat(48) { i ->
                    val x = size.width * (i + .5f) / 48
                    val h = size.height * (.26f + .19f * sin(i * .52f) * sin(i * .17f))
                    drawLine(accent, Offset(x, center.y-h), Offset(x, center.y+h), size.width/80)
                }
            }
            "timeline" -> {
                var fraction by remember(track.title) { mutableFloatStateOf(0f) }
                LaunchedEffect(player, track.playing, track.title) {
                    do {
                        val duration = player?.duration ?: 0L
                        fraction = if (duration > 0) (player!!.currentPosition.toFloat()/duration).coerceIn(0f,1f) else 0f
                        delay(500)
                    } while (track.playing)
                }
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                    color = accent, trackColor = fg.copy(alpha = .15f))
            }
            "transport" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ action { seekToPrevious() } }, enabled = track.enabled) { Text("Prev", color = fg) }
                Button({ action { if (isPlaying) pause() else play() } }, enabled = track.enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color(style.background))) {
                    Text(if (track.playing) "Pause" else "Play")
                }
                TextButton({ action { seekToNext() } }, enabled = track.enabled) { Text("Next", color = fg) }
            }
        }
    }
}
