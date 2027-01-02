package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import `in`.nishantapps.vesper.playback.lyrics.isInstrumentalLyric
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

// Only the active native UI supplies a renderer. Never keep RoomModel in a global callback.
internal val LocalPackLyrics = staticCompositionLocalOf<(@Composable (Modifier) -> Unit)?> { null }

/** Do not guess lyric timings. These are provider-supplied timed captions. */
internal fun orderedPlaybackCues(cues: List<YouTubeTranscriptCue>): List<YouTubeTranscriptCue> =
    cues.filter { it.startOffsetMs >= 0 && it.text.isNotBlank() }
        .sortedBy { it.startOffsetMs }.distinctBy { it.startOffsetMs to it.text }

internal fun activePlaybackCue(cues: List<YouTubeTranscriptCue>,position: Long): Int {
    var low=0; var high=cues.lastIndex; var found=-1
    while(low<=high) {
        val middle=(low+high) ushr 1
        if(cues[middle].startOffsetMs<=position) { found=middle; low=middle+1 }
        else high=middle-1
    }
    return found
}

/** A lyric stays active for its entire provider-supplied line interval,
 * including pauses between timed words. Gaps between lines remain inactive. */
internal fun activeSungCue(cues:List<YouTubeTranscriptCue>,position:Long):Int {
    val index=activePlaybackCue(cues,position)
    val cue=cues.getOrNull(index) ?: return -1
    if(isInstrumentalLyric(cue.text) || cue.durationMs<=0 ||
        position-cue.startOffsetMs>=cue.durationMs)return -1
    return index
}

/** Lazy list item offsets and viewportStart are in the same coordinate system.
 * Account for content padding and the measured line height, not just the item top. */
internal fun videoLyricCenterDelta(itemOffset:Int,itemHeight:Int,viewportStart:Int,viewportEnd:Int):Float {
    val height=(viewportEnd-viewportStart).coerceAtLeast(0)
    if(height<=0)return 0f
    val target=if(itemHeight>=height)viewportStart.toFloat()
        else viewportStart+height*.48f-itemHeight*.5f
    return itemOffset-target
}
