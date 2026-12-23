package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import `in`.nishantapps.vesper.playback.video.AudioVideoAlignment
import `in`.nishantapps.vesper.playback.video.FingerprintAnchor
import org.junit.Assert.*
import org.junit.Test

class PlayerLyricDocumentTest {
    private val hindi=YouTubeTranscriptCue(10_000,2_000,"नमस्ते दुनिया")
    private val roman=YouTubeTranscriptCue(10_000,2_000,"Namaste duniya")
    private val better=RichLyrics(listOf(WordLyricLine(roman,
        listOf(TimedWord(0,7,10_000,10_800),TimedWord(8,14,10_800,12_000)),
        translation="Hello world")),"audio","credit","id",LyricsSource.BETTER)

    @Test fun noVideoAlignmentUsesExactlyTheChosenRomanScriptEvenWithNativeHindiAvailable() {
        val chosen=selectPlayerLyricDocument(hindi.text,listOf(hindi),better,"YouTube Music")
        assertEquals(better,chosen.rich)
        assertEquals(listOf(roman),chosen.cues)
        assertEquals(roman.text,chosen.untimedText)
    }

    @Test fun providerRefreshDuringVideoCannotReplacePinnedAudioLyrics() {
        val audio=selectPlayerLyricDocument(hindi.text,listOf(hindi),better,"YouTube Music")
        val pin=PinnedPlayerLyrics("song",audio)
        val refreshed=selectPlayerLyricDocument(hindi.text,listOf(hindi),null,"YouTube Music")
        assertEquals(hindi.text,refreshed.untimedText)
        val videoSource=pin.forTrack("song") ?: refreshed
        val video=retimeVideoLyrics(videoSource.rich,videoSource.cues,
            AudioVideoAlignment(listOf(FingerprintAnchor(10_000,14_250))),90_000,95_000)
        assertEquals(roman.text,video.cues.single().text)
        assertEquals(14_250L,video.rich!!.lines.single().words.first().startMs)
        assertEquals(LyricsSource.BETTER,video.rich.provider)
        val returnedToAudio=pin.forTrack("song") ?: refreshed
        assertEquals(roman.text,returnedToAudio.untimedText)
        assertEquals(10_000L,returnedToAudio.rich!!.lines.single().words.first().startMs)
        assertNull(pin.forTrack("another-song"))
    }

    @Test fun lineTimedFallbackAlsoKeepsItsScriptIfVideoTimingIsUnavailable() {
        val chosen=selectPlayerLyricDocument(hindi.text,listOf(roman),null,"Synced lyrics")
        assertEquals(roman.text,chosen.untimedText)
        assertNull(chosen.rich)
    }

    @Test fun unopenedAudioLyricsDoNotPinAnIncompleteNativeFallback() {
        val plain=selectPlayerLyricDocument(hindi.text,emptyList(),null,"YouTube Music")
        assertFalse(plain.shouldPinBeforeVideo(displayed=false))
        assertTrue(plain.shouldPinBeforeVideo(displayed=true))
        val wordTimed=selectPlayerLyricDocument(hindi.text,listOf(hindi),better,"YouTube Music")
        assertTrue(wordTimed.shouldPinBeforeVideo(displayed=false))
    }

    @Test fun plainLyricsRemainAvailableWithoutAnyTiming() {
        val chosen=selectPlayerLyricDocument(hindi.text,emptyList(),null,"YouTube captions")
        assertTrue(chosen.hasContent)
        assertEquals(hindi.text,chosen.untimedText)
        assertFalse(selectPlayerLyricDocument("",emptyList(),null,"YouTube captions").hasContent)
    }
}
