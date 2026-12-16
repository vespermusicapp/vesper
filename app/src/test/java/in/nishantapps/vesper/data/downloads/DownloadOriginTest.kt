package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadOriginTest {
    @Test fun networkDownloadsAreSeparateFromDeviceCopies() {
        val managed=setOf("remote","link","copied","legacyImport")
        val sources=mapOf("yt-song-AbCdEf12345" to "remote",
            "link:https://example.org/song.mp3" to "link","local-original" to "copied",
            "yt-song-ZYXWVUT1234" to "removed")
        assertEquals(setOf("remote","link"),appDownloadIds(managed,sources))
        assertEquals(setOf("copied","legacyImport"),managed-appDownloadIds(managed,sources))
    }
    @Test fun malformedAndMissingOriginsDoNotClassifyAsDownloads() {
        assertEquals(emptySet<String>(),appDownloadIds(setOf("a","b","c"),
            mapOf("yt-song-bad" to "a","link:file:///music.mp3" to "b")))
    }
}
