package `in`.nishantapps.vesper.playback.car

import android.content.ComponentName
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import `in`.nishantapps.vesper.fixtures.IsolatedLibraryFixture
import `in`.nishantapps.vesper.playback.PlaybackService
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

@UnstableApi
class CarLibraryDeviceTest {
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private val app get()=instrument.targetContext.applicationContext
    private fun <T> main(block:()->T):T {
        var result:Result<T>?=null
        instrument.runOnMainSync { result=runCatching(block) }
        return result!!.getOrThrow()
    }

    @Test fun realMediaBrowserDiscoversLocalLibraryAndResolvesQueueWithoutExternalUri() {
        check(app.packageName.endsWith(".cachecheck"))
        IsolatedLibraryFixture(app).use { fixture ->
            val future=main{MediaBrowser.Builder(app,SessionToken(app,ComponentName(app,PlaybackService::class.java))).buildAsync()}
            val browser=future.get(25,TimeUnit.SECONDS)
            try {
                val root=main{browser.getLibraryRoot(null)}.get(15,TimeUnit.SECONDS)
                assertEquals(LibraryResult.RESULT_SUCCESS,root.resultCode)
                assertEquals(CAR_ROOT,root.value!!.mediaId)
                val tabs=main{browser.getChildren(CAR_ROOT,0,Int.MAX_VALUE,null)}.get(15,TimeUnit.SECONDS).value!!
                assertEquals(listOf(CAR_SONGS,CAR_LIKED,CAR_RECENT,CAR_PLAYLISTS),tabs.map{it.mediaId})
                assertTrue(tabs.all{it.mediaMetadata.isBrowsable==true && it.mediaMetadata.isPlayable==false})
                val songs=main{browser.getChildren(CAR_SONGS,0,Int.MAX_VALUE,null)}.get(15,TimeUnit.SECONDS).value!!
                assertEquals(listOf(fixture.first.title,fixture.second.title),songs.map{it.mediaMetadata.title.toString()})
                assertTrue(songs.all{it.mediaMetadata.isPlayable==true && it.localConfiguration==null})
                val likes=main{browser.getChildren(CAR_LIKED,0,1,null)}.get(15,TimeUnit.SECONDS).value!!
                assertEquals(songs.first().mediaMetadata.title,likes.single().mediaMetadata.title)
                assertEquals(1,main{browser.getChildren(CAR_SONGS,1,1,null)}.get(15,TimeUnit.SECONDS).value!!.size)
                assertTrue(main{browser.getChildren(CAR_SONGS,2,1,null)}.get(15,TimeUnit.SECONDS).value!!.isEmpty())
                val lists=main{browser.getChildren(CAR_PLAYLISTS,0,Int.MAX_VALUE,null)}.get(15,TimeUnit.SECONDS).value!!
                val tracks=main{browser.getChildren(lists.single().mediaId,0,Int.MAX_VALUE,null)}.get(15,TimeUnit.SECONDS).value!!
                assertEquals(listOf(fixture.second.title,fixture.first.title),tracks.map{it.mediaMetadata.title.toString()})
                assertEquals(LibraryResult.RESULT_SUCCESS,main{browser.search("amber skies",null)}.get(15,TimeUnit.SECONDS).resultCode)
                val search=main{browser.getSearchResult("amber skies",0,100,null)}.get(15,TimeUnit.SECONDS).value!!
                assertEquals(fixture.first.title,search.single().mediaMetadata.title.toString())
                assertNotEquals(LibraryResult.RESULT_SUCCESS,
                    main{browser.getItem("car:songs/local-unknown")}.get(15,TimeUnit.SECONDS).resultCode)
                // Controller-supplied URI is ignored. Do not prepare or play the
                // empty test placeholders; verify the actual queue identity.
                val spoof=MediaItem.Builder().setMediaId(tracks.first().mediaId)
                    .setUri("file:///not-a-library-item").build()
                main { browser.pause();browser.setMediaItem(spoof) }
                val deadline=SystemClock.elapsedRealtime()+15000
                while(SystemClock.elapsedRealtime()<deadline && main{browser.currentMediaItem?.mediaId}!=fixture.second.id)
                    SystemClock.sleep(100)
                assertEquals(fixture.second.id,main{browser.currentMediaItem?.mediaId})
                assertEquals(2,main{browser.mediaItemCount})
                assertEquals(fixture.first.id,main{browser.getMediaItemAt(1).mediaId})
                assertFalse(main{browser.playWhenReady})
            } finally {
                main { browser.pause();browser.clearMediaItems();MediaController.releaseFuture(future) }
            }
        }
    }
}
