package `in`.nishantapps.vesper.data.catalog

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicVideoMatcherTest {
    private fun song(title: String, artist: String, seconds: Int, id: String = "local-1") =
        MusicVideoQuery(id, title, artist, seconds * 1000L)
    private fun video(id: String, title: String, channel: String, seconds: Int, views: Long = 1_000_000L,
                      verified: Boolean = false, artist: Boolean = false) =
        VideoCandidate(id, title, channel, seconds, views, verified || artist, artist)

    @Test fun officialVideoWinsOverLyricAudioAndUploads() {
        val results = listOf(
            video("lyricvideo1", "The Weeknd - Blinding Lights (Lyrics)", "Fan Lyrics", 200, 90_000_000),
            video("audioonly01", "The Weeknd - Blinding Lights (Official Audio)", "The Weeknd", 201, 900_000_000, artist = true),
            video("topictrack1", "Blinding Lights", "The Weeknd - Topic", 200, 5_000_000),
            video("officialvid", "The Weeknd - Blinding Lights (Official Video)", "The Weeknd", 263, 900_000_000, artist = true)
        )
        assertEquals("officialvid", rankMusicVideos(song("Blinding Lights", "The Weeknd", 200), results).first().id)
        assertFalse(rankMusicVideos(song("Blinding Lights", "The Weeknd", 200), results).any { it.id == "topictrack1" })
    }

    @Test fun rejectsOtherRenditionsUnlessTheSongIsOne() {
        val original = song("Hurt", "Johnny Cash", 218)
        for (title in listOf("Johnny Cash - Hurt (Live)", "Johnny Cash - Hurt (Remix)", "Hurt - Johnny Cash cover",
            "Johnny Cash Hurt 8D", "Johnny Cash - Hurt slowed + reverb", "Johnny Cash Hurt karaoke"))
            assertNull(title, musicVideoScore(original, video("aaaaaaaaaaa", title, "Johnny Cash", 218)))
        val live = song("Hurt (Live)", "Johnny Cash", 218)
        assertNotNull(musicVideoScore(live, video("aaaaaaaaaaa", "Johnny Cash - Hurt (Live)", "Johnny Cash", 218)))
        assertNull(musicVideoScore(live, video("aaaaaaaaaaa", "Johnny Cash - Hurt (Official Video)", "Johnny Cash", 218)))
        // A word in the title itself is not a rendition.
        assertNotNull(musicVideoScore(song("Live Forever", "Oasis", 276), video("aaaaaaaaaaa", "Oasis - Live Forever", "Oasis", 280)))
    }

    @Test fun wrongSongArtistOrLengthIsRejected() {
        val query = song("Nights", "Frank Ocean", 308)
        assertNull(musicVideoScore(query, video("aaaaaaaaaaa", "Frank Ocean - Ivy", "Frank Ocean", 308)))
        assertNull(musicVideoScore(query, video("aaaaaaaaaaa", "Nights (Official Video)", "Somebody Else", 308, verified = true)))
        assertNull(musicVideoScore(query, video("aaaaaaaaaaa", "Frank Ocean - Nights", "x", 60)))
        assertNull(musicVideoScore(query, video("aaaaaaaaaaa", "Frank Ocean - Nights", "x", 3600)))
        assertTrue(rankMusicVideos(query, emptyList()).isEmpty())
    }

    @Test fun filmSongsMatchThroughTheLabelAndKeepTheirLanguage() {
        val query = song("Naatu Naatu (From \"RRR\")", "Rahul Sipligunj, Kaala Bhairava", 215)
        val results = listOf(
            video("tamilvideo1", "Naattu Koothu Naatu Naatu Tamil Full Video Song", "Label", 275, 80_000_000, verified = true),
            video("teluguvideo", "Naatu Naatu Full Video Song | RRR | NTR, Ram Charan", "Label", 275, 200_000_000, verified = true)
        )
        assertEquals("teluguvideo", rankMusicVideos(query, results).first().id)
        // One common word on a label channel is not enough evidence without the artist.
        assertNull(musicVideoScore(song("Hurt", "Johnny Cash", 218), video("aaaaaaaaaaa", "Hurt video song", "Label", 218, verified = true)))
    }

    @Test fun anotherMusiciansBadgeDoesNotBeatTheArtistsOwnVideo() {
        val query = song("Despacito", "Luis Fonsi, Daddy Yankee", 229)
        assertEquals("fonsivideo1", rankMusicVideos(query, listOf(
            video("djreupload1", "Luis Fonsi, Despacito ft,Daddy Yankee (Official Video)", "DJ DY", 282, 76_731_220, artist = true),
            video("fonsivideo1", "Luis Fonsi - Despacito ft. Daddy Yankee", "Luis Fonsi", 282, 9_215_526_930, artist = true)
        )).first().id)
    }

    @Test fun albumAudioOnAnArtistChannelIsNotAVideo() {
        val query = song("Naatu Naatu (From \"RRR\")", "Rahul Sipligunj, Kaala Bhairava", 215, "yt-track-albumaudio1")
        assertNull(musicVideoScore(query, video("albumaudio1", "Naatu Naatu", "Rahul Sipligunj", 215, 25_625_458, artist = true)))
        assertNull(musicVideoScore(query, video("interview01", "'Naatu Naatu' singers Kaala Bhairava & Rahul Sipligunj", "News", 158, verified = true)))
    }

    @Test fun indicVowelSignsAndLatinAccentsAreHandled() {
        assertNotNull(musicVideoScore(song("याड लागलं", "अजय-अतुल", 315), video("aaaaaaaaaaa", "याड लागलं | अजय-अतुल | Video Song", "Zee", 315)))
        assertNull(musicVideoScore(song("दिल", "अजय-अतुल", 315), video("aaaaaaaaaaa", "दल अजय-अतुल", "Zee", 315)))
        assertNotNull(musicVideoScore(song("Déjà vu", "Beyoncé", 240), video("aaaaaaaaaaa", "Beyonce - Deja Vu", "Beyonce", 240)))
    }

    @Test fun ownUploadIsPreferredAndUnknownArtistsAreNotSearched() {
        val query = song("Midnight City", "M83", 244, "yt-track-ownupload01")
        assertEquals("ownupload01", query.ownVideoId)
        val ranked = rankMusicVideos(query, listOf(
            video("otherupload", "M83 - Midnight City (Official Video)", "Label", 244),
            video("ownupload01", "M83 - Midnight City (Official Video)", "Label", 244)))
        assertEquals("ownupload01", ranked.first().id)
        val local = song("Song", "<unknown>", 100)
        assertNull(local.ownVideoId)
        assertEquals("Song official (music video)", local.searchText)
        assertEquals("Song (music video)",local.alternateSearchText)
        assertEquals("Midnight City M83 official (music video)",query.searchText)
        assertEquals("Midnight City M83 (music video)",query.alternateSearchText)
    }

    @Test fun parsesSearchRows() {
        fun row(id: String, length: String?, badge: String) = """{"videoRenderer":{"videoId":"$id",
            "title":{"runs":[{"text":"A "},{"text":"song"}]},"ownerText":{"runs":[{"text":"Channel"}]},
            ${length?.let { "\"lengthText\":{\"simpleText\":\"$it\"}," }.orEmpty()}
            "viewCountText":{"simpleText":"1,234,567 views"},
            "ownerBadges":[{"metadataBadgeRenderer":{"style":"$badge"}}]}}"""
        val rows = parseVideoSearch(JSONObject("""{"contents":[${row("aaaaaaaaaaa", "4:23", "BADGE_STYLE_TYPE_VERIFIED_ARTIST")},
            ${row("bbbbbbbbbbb", "1:02:03", "BADGE_STYLE_TYPE_VERIFIED")},${row("ccccccccccc", null, "")},
            ${row("bad id", "1:00", "")},${row("aaaaaaaaaaa", "4:23", "")}]}"""))
        assertEquals(listOf(
            VideoCandidate("aaaaaaaaaaa", "A song", "Channel", 263, 1_234_567, verified = true, officialArtist = true),
            VideoCandidate("bbbbbbbbbbb", "A song", "Channel", 3723, 1_234_567, verified = true)), rows)
        assertNull(clockSeconds("LIVE"))
        assertNull(clockSeconds(""))
    }

    @Test fun keptIdsSurviveStorage() {
        val links = linkedMapOf("yt-track-aaaaaaaaaaa" to "bbbbbbbbbbb", "content://x\n\"1\"" to "ccccccccccc")
        assertEquals(links, decodeMusicVideoLinks(encodeMusicVideoLinks(links)))
        assertTrue(decodeMusicVideoLinks("not json\n{\"t\":\"a\",\"v\":\"bad\"}").isEmpty())
        assertTrue(decodeMusicVideoLinks(null).isEmpty())
    }

    @Test fun channelIdentityCanConfirmAnArtistAlias() {
        val id = "UC" + "a".repeat(22)
        val query = song("Home", "Artist Name", 210).copy(artistChannelIds=setOf(id))
        val candidate = video("aaaaaaaaaaa", "Home (Official Video)", "ArtistVEVO", 224, verified=true)
            .copy(channelId=id)
        assertNotNull(musicVideoScore(query,candidate))
        assertNull(musicVideoScore(query,candidate.copy(channelId="UC"+"b".repeat(22))))
    }

    @Test fun thumbnailWarningIsSoftAndDurationOutweighsViews() {
        val query=song("Blinding Lights","The Weeknd",200)
        val near=video("aaaaaaaaaaa","The Weeknd - Blinding Lights (Official Video)","The Weeknd",204,1_000L,artist=true)
        val far=video("bbbbbbbbbbb","The Weeknd - Blinding Lights (Official Video)","The Weeknd",295,1_000_000_000L,artist=true)
        assertEquals(near.id,rankMusicVideos(query,listOf(far,near)).first().id)
        val other=near.copy(id="ccccccccccc")
        assertEquals(other.id,rankMusicVideos(query,listOf(near,other),setOf(near.id)).first().id)
        assertEquals(near.id,rankMusicVideos(query,listOf(near),setOf(near.id)).single().id)
    }

    @Test fun perceptualThumbnailHashChecksBothShapeAndColor() {
        val pixels=IntArray(72) { i -> val v=(i%9)*25; (255 shl 24) or (v shl 16) or (v shl 8) or v }
        val original=artworkSignature(pixels)
        assertTrue(similarArtwork(original,artworkSignature(pixels.copyOf())))
        assertFalse(similarArtwork(original,artworkSignature(pixels.reversedArray())))
        assertFalse(similarArtwork(ArtworkSignature(0,220,0,0),ArtworkSignature(0,0,220,0)))
    }
}
