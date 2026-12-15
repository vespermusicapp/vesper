package `in`.nishantapps.vesper.ui.player.share

import org.junit.Assert.*
import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import `in`.nishantapps.vesper.playback.lyrics.*
import org.junit.Test

class StoryClipTest {
    private val cues=listOf(ClipCue(1000,"first"),ClipCue(4000,"second"))
    @Test fun cueBoundaries() {
        assertEquals(-1,activeStoryCue(cues,999))
        assertEquals(0,activeStoryCue(cues,1000))
        assertEquals(1,activeStoryCue(cues,4000))
        assertEquals(-1,activeStoryCue(cues,16000))
    }
    @Test fun minimalHidesLyrics() {
        assertEquals(0f,storyLyricOpacity(3000,15000,3000,1000,4000,ClipMode.PLAYER),0f)
    }
    @Test fun hybridKeepsLyricsAtClipEdges() {
        assertEquals(1f,storyLyricOpacity(1000,15000,2000,1000,4000,ClipMode.BOTH),0f)
        assertEquals(1f,storyLyricOpacity(3000,15000,3000,1000,4000,ClipMode.BOTH),0f)
        assertEquals(1f,storyLyricOpacity(14500,15000,3000,1000,4000,ClipMode.BOTH),0f)
    }
    @Test fun lyricFadesAtBoundaries() {
        assertEquals(.5f,storyLyricOpacity(110,15000,1110,1000,4000,ClipMode.LYRICS),.001f)
        assertEquals(.5f,storyLyricOpacity(2890,15000,3890,1000,4000,ClipMode.LYRICS),.001f)
    }

    @Test fun wordTimingSurvivesClipConversion() {
        val cue=YouTubeTranscriptCue(1000,2000,"one two")
        val words=listOf(TimedWord(0,3,1000,1800),TimedWord(4,7,1800,2800))
        val rich=RichLyrics(listOf(WordLyricLine(cue,words)),"","","")
        val result=clipCues(richLyricLines(rich)).single()
        assertEquals(words,result.words)
        assertEquals(.5f,result.words.first().progress(1400),.001f)
        assertEquals(0f,result.words.last().progress(1400),.001f)
        assertEquals(1f,result.words.last().progress(2900),.001f)
    }
    @Test fun plainLinesAndInvalidWordOffsetsNeverInventTiming() {
        val cue=YouTubeTranscriptCue(1000,2000,"test")
        val rich=RichLyrics(listOf(WordLyricLine(cue,listOf(TimedWord(-1,3,1000,1500),
            TimedWord(0,10,1000,1500),TimedWord(0,4,1800,1500)))),"","","")
        assertTrue(clipCues(richLyricLines(rich)).single().words.isEmpty())
        assertTrue(clipCues(LyricLines(listOf(cue),"Example",20)).single().words.isEmpty())
    }
    @Test fun easedLineMotionIsBoundedAndDeterministic() {
        assertEquals(0f,storyLineMotion(900,1000),0f)
        assertEquals(.5f,storyLineMotion(1160,1000),.001f)
        assertEquals(1f,storyLineMotion(1320,1000),0f)
        assertTrue(storyLineMotion(1080,1000)<.25f)
        assertTrue(storyLineMotion(1240,1000)>.75f)
    }
}
