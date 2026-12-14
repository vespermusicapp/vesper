package `in`.nishantapps.vesper.data.downloads

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import `in`.nishantapps.vesper.playback.lyrics.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DownloadedLyricsTest {
    private val lyrics=RichLyrics(
        listOf(WordLyricLine(YouTubeTranscriptCue(1000,2000,"One two"),
            listOf(TimedWord(0,3,1000,2000),TimedWord(4,7,2000,3000)),
            "Sample translation","Sample reading")),
        "abcdefghijk","Test author","test",LyricsSource.UNISON)

    @Test fun savedCopyPreservesTimingsAttributionAndSmallDurationRounding() {
        val raw=DownloadedLyricsCodec.encode("true:1",180,lyrics)!!
        assertEquals(lyrics,DownloadedLyricsCodec.decode(raw,"true:1",180))
        assertEquals(lyrics,DownloadedLyricsCodec.decode(raw,"true:1",181))
        assertEquals(lyrics,DownloadedLyricsCodec.decode(raw,"true:1",178))
        assertNull(DownloadedLyricsCodec.decode(raw,"true:1",183))
        assertNull(DownloadedLyricsCodec.decode(raw,"true:2",180))
    }

    @Test fun corruptOrInvalidCopiesAreRejected() {
        assertNull(DownloadedLyricsCodec.decode("{}", "true:1",180))
        assertNull(DownloadedLyricsCodec.encode("true:1",0,lyrics))
        assertNull(DownloadedLyricsCodec.encode("true:1",180,lyrics.copy(lines=emptyList())))
    }

    @Test fun canonicalFileIsIndependentOfOnlineTrackIdAndNotCacheEvictable() {
        val id="local-12345678-1234-1234-1234-123456789abc"
        val file=DownloadLyrics.file(File("lyrics"),id)!!
        assertEquals("$id.download.json",file.name)
        assertFalse(file.name.matches(Regex("[a-f0-9]{64}\\.json")))
        assertNull(DownloadLyrics.file(File("lyrics"),"../unexpected"))
        assertNull(DownloadLyrics.file(File("lyrics"),"yt-track-abcdefghijk"))
    }
}
