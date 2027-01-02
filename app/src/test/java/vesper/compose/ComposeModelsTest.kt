package vesper.compose

import org.junit.Assert.*
import org.junit.Test
import vesper.compose.model.*
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.Track
import `in`.nishantapps.vesper.core.model.Screen
import `in`.nishantapps.vesper.data.downloads.DownloadTask
import `in`.nishantapps.vesper.data.catalog.YouTubeAccountInfo

class ComposeModelsTest {
    @Test fun sharedTypesDoNotCopyQueueOrLoseNavigationData() {
        val target = SdkDestination("MPRE123", "Album", SdkMediaKind.ALBUM)
        val track: Track = SdkTrack("Song", 82, "content://music/5", "5",
            destinations = SdkDestinations(album = target))
        val queue = listOf(track)
        val album: Record = SdkAlbum("1", "Test", "Artist", SdkSource.LOCAL, "", tracks = queue)
        val sdk: SdkAlbum = album
        assertSame(queue, sdk.tracks)
        assertSame(target, sdk.tracks.single().destinations.album)
        assertEquals(SdkScreen.PLAYER, Screen.valueOf("PLAYER"))
        val account: YouTubeAccountInfo = SdkAccount("Listener", null, null)
        assertEquals("Listener", account.name)
    }

    @Test fun downloadIdentityAndPrioritySurviveSdkBoundary() {
        val task: DownloadTask = SdkDownload("a", "Song", "Artist", "yt-track-abcdefghijk",
            null, null, SdkDownloadQuality.HIGH, "library")
        assertEquals("remote:abcdefghijk", task.key)
        assertEquals(SdkDownloadState.ACTIVE, task.state(setOf("a")))
        assertEquals(SdkDownloadState.FAILED, task.copy(error = "error").state(setOf("a")))
        assertEquals(SdkDownloadState.WAITING, task.copy(wifiHold = true).state(emptySet()))
        assertTrue(task.sameAudioAs(task.copy(id = "b")))
    }

    @Test fun playbackPortExposesSdkAlbum() {
        assertSame(SdkAlbum::class.java, SdkPlaybackState::class.java.getMethod("getCurrentRecord").returnType)
        assertSame(SdkPlaybackState::class.java, NativeSession::class.java.getMethod("getPlayback").returnType)
    }
}
