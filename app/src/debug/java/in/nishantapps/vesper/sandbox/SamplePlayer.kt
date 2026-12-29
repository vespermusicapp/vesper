package `in`.nishantapps.vesper.sandbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal data class NowPlaying(val title: String = "", val artist: String = "", val playing: Boolean = false)

@Composable
internal fun SamplePlayer(track: NowPlaying, toggle: () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFFC7AD))) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF181512)).padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(track.title.ifBlank { "Start a song in Vesper" }, color = Color.White,
                style = MaterialTheme.typography.headlineMedium)
            Text(track.artist, color = Color.LightGray)
            Spacer(Modifier.height(24.dp))
            Button(onClick = toggle, enabled = track.title.isNotBlank()) {
                Text(if (track.playing) "Pause" else "Play")
            }
        }
    }
}
