package `in`.nishantapps.vesper.playback.video

import `in`.nishantapps.vesper.playback.buildNativePlayerBody
import `in`.nishantapps.vesper.playback.nativePlayerHeaders
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class MusicVideoStreamsTest {
    private val host = "https://rr1---sn-test.googlevideo.com/videoplayback?a=1&b=2"
    private fun format(itag: Int, mime: String, height: Int = 0, url: String = host) = JSONObject()
        .put("itag", itag).put("mimeType", mime).put("url", url).put("bitrate", itag * 1000)
        .put("initRange", JSONObject().put("start", "0").put("end", "739"))
        .put("indexRange", JSONObject().put("start", "740").put("end", "1363"))
        .put("approxDurationMs", "262049")
        .apply { if (height > 0) put("height", height).put("width", height * 16 / 9).put("fps", 24) }
    private val h264 = "video/mp4; codecs=\"avc1.640028\""
    private val aac = "audio/mp4; codecs=\"mp4a.40.2\""
    private fun player(vararg formats: JSONObject, hls: String? = null) = JSONObject()
        .put("streamingData", JSONObject().put("adaptiveFormats", JSONArray(formats.toList())).apply { hls?.let { put("hlsManifestUrl", it) } })

    @Test fun buildsOneManifestFromSeparateAudioAndVideo() {
        val streams = parseMusicVideoStreams("aaaaaaaaaaa", player(format(137, h264, 1080), format(134, h264, 360),
            format(248, "video/webm; codecs=\"vp9\"", 1080), format(140, aac)))
        assertEquals(262049L, streams.durationMs)
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(streams.dashManifest()!!.byteInputStream())
        assertEquals("PT262.049S", document.documentElement.getAttribute("mediaPresentationDuration"))
        assertEquals(3, document.getElementsByTagName("AdaptationSet").length)
        assertEquals(4, document.getElementsByTagName("Representation").length)
        assertEquals(host, document.getElementsByTagName("BaseURL").item(0).textContent)
        assertEquals("740-1363", document.getElementsByTagName("SegmentBase").item(0).attributes.getNamedItem("indexRange").nodeValue)
        assertEquals("0-739", document.getElementsByTagName("Initialization").item(0).attributes.getNamedItem("range").nodeValue)
    }

    @Test fun skipsDubbedCompressedAndUntrustedFormats() {
        val streams = parseMusicVideoStreams("aaaaaaaaaaa", player(
            format(137, h264, 1080), format(140, aac),
            format(141, aac).put("audioTrack", JSONObject().put("audioIsDefault", false)),
            format(142, aac).put("isDrc", true),
            format(136, h264, 720, "https://example.com/videoplayback"),
            format(135, h264, 480).also { it.remove("indexRange") }))
        assertEquals(listOf(137, 140), streams.formats.map { it.itag })
    }

    @Test fun fallsBackToHlsAndRejectsVideosWithoutStreams() {
        val hls = "https://manifest.googlevideo.com/api/manifest/hls_variant/x/file/index.m3u8"
        val streams = parseMusicVideoStreams("aaaaaaaaaaa", player(format(140, aac), hls = hls))
        assertNull(streams.dashManifest())
        assertEquals(hls, streams.hlsUrl)
        assertThrows(MusicVideoUnavailable::class.java) {
            parseMusicVideoStreams("aaaaaaaaaaa", player(format(140, aac), hls = "https://example.com/api/manifest/x"))
        }
        assertThrows(MusicVideoUnavailable::class.java) { parseMusicVideoStreams("aaaaaaaaaaa", JSONObject()) }
    }

    @Test fun signedUrlsStayOutOfLogs() {
        val streams = parseMusicVideoStreams("aaaaaaaaaaa", player(format(137, h264, 1080), format(140, aac)))
        assertFalse("googlevideo" in streams.toString() + streams.formats)
    }

    @Test fun playerRequestCarriesVisitorDataAndNoAccount() {
        val client = buildNativePlayerBody(VisionOsPlayer, "aaaaaaaaaaa", "en", "IN", "visitor").getJSONObject("context").getJSONObject("client")
        assertEquals("VISIONOS", client.getString("clientName"))
        assertEquals("visitor", client.getString("visitorData"))
        val headers = nativePlayerHeaders(VisionOsPlayer, "visitor")
        assertEquals("101", headers["X-YouTube-Client-Name"])
        assertEquals("visitor", headers["X-Goog-Visitor-Id"])
        assertTrue(headers.keys.none { it.equals("Cookie", true) || it.equals("Authorization", true) })
    }

    @Test fun switchingKeepsThePlaceOnlyForMatchingLengths() {
        assertEquals(60_000L, musicVideoHandoff(60_000L, 262_000L, 265_000L))
        assertEquals(257_000L, musicVideoHandoff(262_000L, 262_000L, 258_000L))
        assertNull(musicVideoHandoff(60_000L, 200_000L, 263_000L))
        assertNull(musicVideoHandoff(60_000L, 0L, 263_000L))
    }
}
