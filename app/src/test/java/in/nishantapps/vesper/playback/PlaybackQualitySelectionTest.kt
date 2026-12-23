package `in`.nishantapps.vesper.playback

import com.metrolist.innertubex.extraction.AudioQuality
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray

class PlaybackQualitySelectionTest {
    private val url="https://example.googlevideo.com/videoplayback"
    @Test fun actualResolverFormatsRetainPropertiesAndDeduplicate() {
        val high=RemoteAudioStream(url,120,itag=251,bitrateKbps=139,
            reportedAudioMime="audio/webm; codecs=opus",sampleRateHz=48000,channelCount=2)
        val low=high.copy(itag=250,bitrateKbps=68)
        val aac=high.copy(itag=140,bitrateKbps=126,reportedAudioMime="audio/mp4; codecs=mp4a.40.2",sampleRateHz=44100)
        val options=distinctStreamOptions(listOfNotNull(streamOption(StreamChoice.SMALL,low),
            streamOption(StreamChoice.LARGE,high),streamOption(StreamChoice.AAC,aac),
            streamOption(StreamChoice.SMALL,high)))
        assertEquals(listOf("Opus · 139 kbps","AAC · 126 kbps","Opus · 68 kbps"),options.map{it.label})
        assertEquals("48 kHz",options[0].sampleRateLabel)
        assertEquals("44.1 kHz",options[1].sampleRateLabel)
        assertNull(streamOption(StreamChoice.LARGE,high.copy(bitrateKbps=0)))
        assertNull(streamOption(StreamChoice.LARGE,high.copy(transport=AudioTransport.HLS)))
    }

    @Test fun recoverySelectsLowerRepresentationAndNeverRepeatsDowngrade() {
        val current=PreparedAudioSource(PlaybackOrigin.YOUTUBE,139,selection=AudioQuality.HIGH,itag=251)
        val tag=recoveryStreamChoice(current,AudioQuality.HIGH,null)!!
        assertEquals(StreamChoice.SMALL,tag.choice)
        val from=tag.recoveryFrom!!
        assertTrue(from.accepts(RemoteAudioStream(url,120,itag=250,bitrateKbps=68)))
        assertFalse(from.accepts(RemoteAudioStream(url,120,itag=251,bitrateKbps=139)))
        assertFalse(from.accepts(RemoteAudioStream(url,120,itag=140,bitrateKbps=160)))
        assertFalse(from.accepts(RemoteAudioStream(url,120,itag=250,bitrateKbps=0)))
        assertNull(recoveryStreamChoice(current,AudioQuality.HIGH,tag))
        assertNull(recoveryStreamChoice(current.copy(selection=AudioQuality.LOW),AudioQuality.HIGH,null))
        assertNull(recoveryStreamChoice(PreparedAudioSource(PlaybackOrigin.LOCAL),AudioQuality.HIGH,null))
    }
    @Test fun recoveryCanUseLossyWhenLosslessFailsAndRespectsExplicitQuality() {
        val tag=recoveryStreamChoice(PreparedAudioSource(PlaybackOrigin.MONOCHROME),AudioQuality.LOW,null)!!
        assertTrue(tag.recoveryFrom!!.lossless)
        assertEquals(StreamChoice.SMALL,tag.choice)
        assertTrue(tag.recoveryFrom!!.accepts(RemoteAudioStream(url,120,itag=250,bitrateKbps=68)))
        assertNull(recoveryStreamChoice(null,AudioQuality.HIGH,StreamChoiceTag(StreamChoice.SMALL)))
        assertEquals(AudioQuality.MP4,recoveryStreamChoice(null,AudioQuality.LOW,StreamChoiceTag(StreamChoice.AAC))!!.recoveryFrom!!.previousQuality)
    }
    @Test fun activeSelectionRequiresMatchingResolvedFormat() {
        val active=activeAudioFormat("song",PreparedAudioSource(PlaybackOrigin.YOUTUBE,139,
            selection=AudioQuality.HIGH,itag=251,sampleRateHz=48000,channels=2),"audio/opus",-1,-1)!!
        assertEquals(139,active.bitrateKbps)
        assertEquals(48000,active.sampleRateHz)
        assertEquals(2,active.channels)
        assertNull(active.bitDepth)
        assertTrue(StreamOption(StreamChoice.LARGE,"Opus",139,251).matches(active))
        assertFalse(StreamOption(StreamChoice.SMALL,"Opus",68,250).matches(active))
        assertFalse(StreamOption(StreamChoice.AAC,"AAC",139,251).matches(active))
        assertFalse(StreamOption(StreamChoice.LOSSLESS,"FLAC").matches(active))
        assertTrue(StreamOption(StreamChoice.LOSSLESS,"FLAC").matches(
            activeAudioFormat("song",PreparedAudioSource(PlaybackOrigin.MONOCHROME),"audio/flac",-1,44100)!!))
    }

    @Test fun nativeResolverUsesReportedAudioNotContainerBitrate() {
        val player=JSONObject().put("playabilityStatus",JSONObject().put("status","OK"))
            .put("streamingData",JSONObject().put("adaptiveFormats",JSONArray().put(JSONObject()
                .put("itag",251).put("url",url).put("mimeType","audio/webm; codecs=opus")
                .put("bitrate",160000).put("averageBitrate",139000)
                .put("audioSampleRate","48000").put("audioChannels",2))))
        val stream=nativeAudioStreamFromPlayer(player,NativePlayerSpecs.IOS)!!
        assertEquals(139,stream.bitrateKbps)
        assertEquals(48000,stream.sampleRateHz)
        assertEquals(2,stream.channelCount)
        assertEquals("Opus · 139 kbps",streamOption(StreamChoice.LARGE,stream)?.label)
    }
}
