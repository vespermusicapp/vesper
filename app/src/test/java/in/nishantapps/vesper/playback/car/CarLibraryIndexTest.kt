package `in`.nishantapps.vesper.playback.car

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.playlists.NativePlaylist
import org.junit.Assert.*
import org.junit.Test

class CarLibraryIndexTest {
    private fun song(id:String,title:String=id,artist:String="Test artist",uri:String="file:///test/$id.wav")=
        Record(id,title,artist,Source.LOCAL,"Local audio",tracks=listOf(Track(title,10,uri,id,artist=artist)))
    private fun index(records:List<Record>,likes:Set<String> = emptySet(),recent:List<String> = emptyList(),
        playlists:List<NativePlaylist> = emptyList(),copies:Map<String,String> = emptyMap())=
        CarLibraryIndex(records,likes,recent,playlists,copies)

    @Test fun onlyStoredLocalTracksAreBrowsable() {
        val stored=song("local-a")
        val remote=song("yt-track-remote",uri="https://example.invalid/audio")
        val injected=song("local-network",uri="https://example.invalid/audio")
        val tree=index(listOf(stored,remote,injected,stored))
        assertEquals(listOf(stored),tree.group(CAR_SONGS)!!.songs)
        assertNull(tree.entry("car:songs/local-network"))
        assertNull(tree.entry("file:///private"))
        assertNull(tree.entry("car:search/local-missing"))
    }

    @Test fun savedCopiesAppearInLikesHistoryAndPlaylistWithoutRemoteLookup() {
        val a=song("local-a","Alpha")
        val b=song("local-b","Beta")
        val ref=Track("Original",10,"https://example.invalid","yt-track-abc")
        val missing=Track("Missing",10,"https://example.invalid","yt-track-other")
        val playlist=NativePlaylist("vesper-playlist-example","Road",tracks=listOf(ref,missing,a.tracks.single(),ref))
        val tree=index(listOf(a,b),setOf("yt-song-abc"),listOf("yt-track-abc","local-a","yt-track-other"),
            listOf(playlist),mapOf("yt-song-abc" to b.id))
        assertEquals(listOf(b.id),tree.group(CAR_LIKED)!!.songs.map{it.id})
        assertEquals(listOf(b.id,a.id),tree.group(CAR_RECENT)!!.songs.map{it.id})
        val group=tree.playlistGroups.single()
        assertEquals(listOf(b.id,a.id),group.songs.map{it.id})
        val entry=tree.entries(group).first()
        assertEquals(b.id,tree.entry(entry.mediaId)!!.song.id)
        assertEquals(playlist.id,tree.entry(entry.mediaId)!!.group.playlist!!.id)
    }

    @Test fun pagingAndSearchAreBoundedAndStable() {
        val records=(0 until 320).map{song("local-"+it,"Song "+it.toString().padStart(3,'0'),"Test Artist")}
        val tree=index(records)
        assertEquals(listOf(150,150,20),tree.subgroups(CAR_SONGS).map{it.songs.size})
        val last=tree.subgroups(CAR_SONGS).last()
        assertEquals(last.songs.last().id,tree.entry(tree.entries(last).last().mediaId)!!.song.id)
        assertEquals(100,tree.search("song test").size)
        assertEquals("local-319",tree.search("ARTIST 319").single().song.id)
        assertTrue(tree.search("missing").isEmpty())
        assertEquals(listOf(2,3),carPage(listOf(0,1,2,3,4),1,2))
        assertTrue(carPage(records,Int.MAX_VALUE,Int.MAX_VALUE).isEmpty())
        assertTrue(carPage(records,-1,10).isEmpty())
        assertTrue(carPage(records,0,0).isEmpty())
        assertEquals(records,carPage(records,0,Int.MAX_VALUE))
    }
}
