package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue

/** The chosen audio lyric document. Playback mode may change its clock, never its source or script. */
internal data class PlayerLyricDocument(
    val rich:RichLyrics?,
    val cues:List<YouTubeTranscriptCue>,
    val plain:String
) {
    val hasContent get()=cues.isNotEmpty() || plain.isNotBlank()
    // If audio lyrics were never shown, allow a pending Better Lyrics/TTML lookup
    // to beat an already-loaded native fallback when video requests lyrics.
    fun shouldPinBeforeVideo(displayed:Boolean)=hasContent && (displayed || rich?.hasWordTiming==true)
    // Do not substitute unrelated plain lyrics when the selected timed document cannot be mapped.
    val untimedText get()=if(cues.isNotEmpty())cues.joinToString("\n"){it.text} else plain
}

internal fun selectPlayerLyricDocument(
    rawText:String,
    fallback:List<YouTubeTranscriptCue>,
    candidate:RichLyrics?,
    timingSource:String
):PlayerLyricDocument {
    val rich=candidate?.takeIf {
        it.hasWordTiming || fallback.isEmpty() || timingSource=="YouTube captions"
    }
    return PlayerLyricDocument(rich,rich?.cues ?: fallback,rawText)
}

/** Keep the visible document stable across a video round trip, even as other providers finish. */
internal data class PinnedPlayerLyrics(val trackId:String,val document:PlayerLyricDocument) {
    fun forTrack(id:String)=document.takeIf{trackId==id}
}
