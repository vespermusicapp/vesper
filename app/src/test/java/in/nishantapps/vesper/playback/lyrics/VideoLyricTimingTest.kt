package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import `in`.nishantapps.vesper.playback.video.AudioVideoAlignment
import `in`.nishantapps.vesper.playback.video.FingerprintAnchor
import org.junit.Assert.*
import org.junit.Test

class VideoLyricTimingTest {
    private fun line(start:Long=10_000,end:Long=12_000)=WordLyricLine(
        YouTubeTranscriptCue(start,end-start,"one two"),
        listOf(TimedWord(0,3,start,start+700),TimedWord(4,7,start+700,end)),
        translation="translated",romanization="roman",
        background=listOf(WordLyricLine(YouTubeTranscriptCue(start+200,600,"echo"),
            listOf(TimedWord(0,4,start+200,start+800)))))
    private fun rich(vararg lines:WordLyricLine)=RichLyrics(lines.toList(),"audio","credit","id",LyricsSource.BETTER)
    @Test fun everyWordLineAndBackingVocalMovesIntoVideoTime() {
        val original=rich(line())
        val alignment=AudioVideoAlignment(listOf(FingerprintAnchor(4_000,7_350),FingerprintAnchor(40_000,43_350)))
        val mapped=retimeVideoLyrics(original,original.cues,alignment,90_000,94_000)
        val result=mapped.rich!!.lines.single()
        assertEquals(13_350L,result.cue.startOffsetMs)
        assertEquals(2_000L,result.cue.durationMs)
        assertEquals(listOf(13_350L,14_050L),result.words.map{it.startMs})
        assertEquals(listOf(14_050L,15_350L),result.words.map{it.endMs})
        assertEquals(13_550L,result.background.single().words.single().startMs)
        assertEquals(14_150L,result.background.single().words.single().endMs)
        assertEquals(original.lines[0].translation,result.translation)
        assertEquals(original.lines[0].romanization,result.romanization)
        assertEquals(LyricsSource.BETTER,mapped.rich.provider)
        assertEquals(10_000L,original.lines.single().words.first().startMs)
        assertEquals(0.5f,result.words[0].progress(13_700),0.001f)
    }
    @Test fun retimesParsedTtmlWordBoundariesWithoutAlteringProviderDocument() {
        val ttml="""<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="10s" end="12s"><span begin="10s" end="10.7s">one</span> <span begin="10.7s" end="12s">two</span></p></div></body></tt>"""
        val source=rich(*parseWordTtml(ttml,90_000).toTypedArray())
        assertTrue(source.hasWordTiming)
        val mapped=retimeVideoLyrics(source,source.cues,AudioVideoAlignment(listOf(FingerprintAnchor(10_000,14_250))),90_000,95_000)
        assertEquals(listOf(14_250L,14_950L),mapped.rich!!.lines.single().words.map{it.startMs})
        assertEquals(listOf(14_950L,16_250L),mapped.rich.lines.single().words.map{it.endMs})
        assertEquals(listOf(10_000L,10_700L),source.lines.single().words.map{it.startMs})
    }
    @Test fun independentWordEndsFollowSmallClockDrift() {
        val original=rich(line(10_000,12_000))
        val alignment=AudioVideoAlignment(listOf(FingerprintAnchor(0,2_000),FingerprintAnchor(60_000,62_900)))
        val result=retimeVideoLyrics(original,original.cues,alignment,60_000,63_000).rich!!.lines.single()
        assertEquals(12_150L,result.cue.startOffsetMs)
        assertEquals(12_861L,result.words[0].endMs)
        assertEquals(14_180L,result.words[1].endMs)
        assertEquals(2_030L,result.cue.durationMs)
    }
    @Test fun insertionSplitsLineAndLeavesSceneWithoutActiveLyrics() {
        val original=rich(WordLyricLine(YouTubeTranscriptCue(19_000,15_000,"one two"),
            listOf(TimedWord(0,3,19_000,20_000),TimedWord(4,7,32_000,33_000))))
        val alignment=AudioVideoAlignment(listOf(FingerprintAnchor(20_000,23_000),FingerprintAnchor(32_000,40_000)))
        val result=retimeVideoLyrics(original,original.cues,alignment,80_000,90_000).rich!!.lines
        assertEquals(listOf("one","two"),result.map{it.cue.text})
        assertEquals(22_000L,result[0].words[0].startMs)
        assertEquals(40_000L,result[1].words[0].startMs)
        assertEquals(0,result[1].words[0].from)
        assertEquals(3,result[1].words[0].to)
        assertTrue(result.none{34_000L in it.cue.startOffsetMs until it.cue.startOffsetMs+it.cue.durationMs})
        assertEquals("one two",original.lines.single().cue.text)
    }
    @Test fun removedIntroAndShortVideoNeverProduceOutOfBoundsTimestamps() {
        val a=YouTubeTranscriptCue(1_000,500,"trimmed")
        val b=YouTubeTranscriptCue(3_500,1_500,"partial")
        val c=YouTubeTranscriptCue(18_000,5_000,"tail")
        val alignment=AudioVideoAlignment(listOf(FingerprintAnchor(10_000,6_000)))
        val result=retimeVideoLyrics(null,listOf(a,b,c),alignment,24_000,16_000).cues
        assertEquals(listOf("partial","tail"),result.map{it.text})
        assertEquals(0L,result[0].startOffsetMs)
        assertEquals(1_000L,result[0].durationMs)
        assertEquals(14_000L,result[1].startOffsetMs)
        assertEquals(2_000L,result[1].durationMs)
    }
    @Test fun omittedSceneAfterAudioCutNeverMakesTimeGoBackwards() {
        val alignment=AudioVideoAlignment(listOf(FingerprintAnchor(20_000,30_000),FingerprintAnchor(32_000,34_000)))
        val spans=alignment.lyricSpans(90_000,100_000)
        assertTrue(spans.zipWithNext().all{(a,b)->a.videoEnd<=b.videoStart && a.audioEnd<=b.audioStart})
    }
    @Test fun linesOutsideMatchedEditAreNotGivenInventedTimes() {
        val original=rich(line(48_000,50_000))
        val alignment=AudioVideoAlignment(listOf(FingerprintAnchor(20_000,23_000),FingerprintAnchor(80_000,95_000)))
        val result=retimeVideoLyrics(original,original.cues,alignment,120_000,140_000)
        assertTrue(result.cues.isEmpty())
    }
}
