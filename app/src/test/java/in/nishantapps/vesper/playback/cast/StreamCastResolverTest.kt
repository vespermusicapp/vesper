package `in`.nishantapps.vesper.playback.cast

import `in`.nishantapps.vesper.playback.AudioTransport
import `in`.nishantapps.vesper.playback.RemoteAudioStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamCastResolverTest {
    private fun stream(url: String, transport: AudioTransport, mime: String? = null) =
        RemoteAudioStream(url = url, ttlSeconds = 600, transport = transport, mimeType = mime)

    @Test fun directUrlIsCastable() {
        val result = castableStream(stream("https://rr3---sn-a5mekn6z.googlevideo.com/videoplayback?id=a", AudioTransport.DIRECT, "audio/mp4; codecs=\"mp4a.40.2\""))
        assertEquals("audio/mp4", result?.mimeType)
        assertEquals(AudioTransport.DIRECT, result?.transport)
    }

    @Test fun rangedUrlIsCastable() {
        val result = castableStream(stream("https://rr1---sn-nx57ynsk.googlevideo.com/videoplayback?c=WEB_REMIX", AudioTransport.RANGED, "audio/webm"))
        assertEquals("audio/webm", result?.mimeType)
        assertEquals(AudioTransport.RANGED, result?.transport)
    }

    @Test fun directUrlDefaultsToMp4Mime() {
        val result = castableStream(stream("https://www.googlevideo.com/videoplayback", AudioTransport.DIRECT))
        assertEquals("audio/mp4", result?.mimeType)
    }

    @Test fun nonGooglevideoDirectUrlIsRejected() {
        assertNull(castableStream(stream("https://cdn.example.com/videoplayback", AudioTransport.DIRECT)))
        assertNull(castableStream(stream("http://rr1---sn-a5mekn6z.googlevideo.com/videoplayback", AudioTransport.DIRECT)))
        assertNull(castableStream(stream("https://user:pass@rr1---sn-a5mekn6z.googlevideo.com/videoplayback", AudioTransport.DIRECT)))
    }

    @Test fun hlsManifestIsCastable() {
        val result = castableStream(stream("https://manifest.googlevideo.com/api/manifest/hls_playlist/id/x", AudioTransport.HLS))
        assertEquals("application/x-mpegurl", result?.mimeType)
        assertEquals(AudioTransport.HLS, result?.transport)
    }

    @Test fun hlsOnYoutubeHostIsCastable() {
        val result = castableStream(stream("https://www.youtube.com/api/manifest/hls_playlist/id/x", AudioTransport.HLS))
        assertEquals("application/x-mpegurl", result?.mimeType)
    }

    @Test fun hlsNonManifestPathIsRejected() {
        assertNull(castableStream(stream("https://www.youtube.com/videoplayback?id=x", AudioTransport.HLS)))
        assertNull(castableStream(stream("https://evil.example.com/manifest/hls_playlist", AudioTransport.HLS)))
    }

    @Test fun sabrIsNeverCastable() {
        assertNull(castableStream(stream("https://rr1---sn-a5mekn6z.googlevideo.com/videoplayback", AudioTransport.SABR)))
    }

    @Test fun bitrateAndItagCarryThrough() {
        val result = castableStream(RemoteAudioStream(
            url = "https://rr2---sn-a5mekn6z.googlevideo.com/videoplayback", ttlSeconds = 600,
            transport = AudioTransport.DIRECT, itag = 140, mimeType = "audio/mp4", bitrateKbps = 129
        ))
        assertEquals(140, result?.itag)
        assertEquals(129, result?.bitrateKbps)
    }
}
