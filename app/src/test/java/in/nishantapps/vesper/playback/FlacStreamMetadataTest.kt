package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test

class FlacStreamMetadataTest {
    private fun header(rate:Int,channels:Int,depth:Int,samples:Long):ByteArray {
        val bytes=ByteArray(42)
        "fLaC".encodeToByteArray().copyInto(bytes)
        bytes[4]=0x80.toByte()
        bytes[7]=34
        val packed=(rate.toLong() shl 44) or ((channels-1).toLong() shl 41) or
            ((depth-1).toLong() shl 36) or samples
        for(i in 0..7)bytes[18+i]=(packed ushr (56-8*i)).toByte()
        return bytes
    }

    @Test fun readsNativeFlacStreamInfoAndPcmRate() {
        val info=parseFlacStreamInfo(header(44100,2,24,44100L*272))
        assertEquals(FlacStreamInfo(44100,2,24,11995200),info)
        assertEquals(2117,info?.pcmBitrateKbps)
        assertEquals(FlacStreamInfo(192000,6,32,0x1abcdef12L),
            parseFlacStreamInfo(header(192000,6,32,0x1abcdef12L)))
    }

    @Test fun rejectsInvalidOrIncompleteHeaders() {
        val valid=header(44100,2,16,44100)
        assertNull(parseFlacStreamInfo(valid.copyOf(41)))
        assertNull(parseFlacStreamInfo(valid.copyOf().apply { this[7]=33 }))
        assertNull(parseFlacStreamInfo(valid.copyOf().apply { this[0]=0 }))
        assertNull(parseFlacStreamInfo(header(0,2,16,1)))
    }

    @Test fun rangeLengthIsNotMistakenForFullFileLength() {
        assertEquals(32000000L,flacObjectLength("bytes 0-41/32000000",42,false))
        assertEquals(32000000L,flacObjectLength("bytes 200-31999999/32000000",31999800,false))
        assertEquals(32000000L,flacObjectLength(null,32000000,true))
        assertNull(flacObjectLength("bytes 0-41/*",42,false))
        assertNull(flacObjectLength(null,42,false))
        assertNull(flacObjectLength("bytes 0-42/42",43,false))
    }

    @Test fun compressedAndPcmRatesAreDistinct() {
        val info=FlacStreamInfo(44100,2,24,44100L*272)
        val source=PreparedAudioSource(PlaybackOrigin.MONOCHROME,
            flacMetadata=FlacMetadata(FlacMetadataSnapshot(info,32000000)))
        val audio=activeAudioFormat("song",source,"audio/flac",-1,44100,2,272000)
        assertEquals("FLAC 24/44.1",audio?.badge)
        assertEquals(24,audio?.bitDepth)
        assertEquals(2,audio?.channels)
        assertEquals(2117,audio?.pcmBitrateKbps)
        assertEquals(941,audio?.bitrateKbps)
        assertTrue(audio?.compressedFileAverage==true)
        assertTrue(audio?.hiRes==true)
    }

    @Test fun missingSizeAndDurationStayUnknown() {
        val info=FlacStreamInfo(44100,2,16,0)
        assertNull(compressedFlacKbps(null,info,272000))
        assertNull(compressedFlacKbps(32000000,info,null))
        assertEquals(941,compressedFlacKbps(32000000,info,272000))
        val source=PreparedAudioSource(PlaybackOrigin.MONOCHROME,flacMetadata=FlacMetadata(FlacMetadataSnapshot(info)))
        val audio=activeAudioFormat("song",source,"audio/flac",-1,44100)
        assertEquals(1411,audio?.pcmBitrateKbps)
        assertNull(audio?.bitrateKbps)
    }
}
