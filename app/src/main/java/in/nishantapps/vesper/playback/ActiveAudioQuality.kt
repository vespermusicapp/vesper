package `in`.nishantapps.vesper.playback

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import com.metrolist.innertubex.extraction.AudioQuality
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class PlaybackOrigin { MONOCHROME, YOUTUBE, LOCAL }
internal data class PreparedAudioSource(val origin: PlaybackOrigin, val bitrateKbps: Int? = null, val flacMetadata:FlacMetadata?=null, val selection:AudioQuality?=null, val itag:Int?=null, val sampleRateHz:Int?=null, val channels:Int?=null)
internal data class ActiveAudioFormat(
    val trackId: String, val origin: PlaybackOrigin, val codec: String,
    val bitrateKbps: Int?, val sampleRateHz: Int?,
    val bitDepth:Int?=null, val channels:Int?=null, val pcmBitrateKbps:Int?=null,
    val compressedFileAverage:Boolean=false, val selection:AudioQuality?=null, val itag:Int?=null
) {
    val sampleRateLabel: String? get() = sampleRateHz?.takeIf { it > 0 }?.let { hz ->
        val whole=hz/1000
        val remainder=(hz%1000).toString().padStart(3,'0').trimEnd('0')
        if(remainder.isEmpty()) "$whole kHz" else "$whole.$remainder kHz"
    }
    val hiRes:Boolean get() = codec=="FLAC" && ((bitDepth ?: 0)>16 || (sampleRateHz ?: 0)>48000)
    val badge: String get() {
        val rate=sampleRateLabel
        return if(codec=="FLAC" && bitDepth!=null && rate!=null)
            "FLAC $bitDepth/${rate.removeSuffix(" kHz")}"
        else listOfNotNull(codec,rate).joinToString(" · ")
    }
}

internal object ActiveAudioQuality {
    private val state = MutableStateFlow<ActiveAudioFormat?>(null)
    val current = state.asStateFlow()
    fun publish(format: ActiveAudioFormat?) { state.value = format }
}

internal fun audioCodec(mime: String?): String? = when (mime) {
    MimeTypes.AUDIO_FLAC, "audio/x-flac" -> "FLAC"
    MimeTypes.AUDIO_OPUS -> "Opus"
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_VORBIS -> "Vorbis"
    MimeTypes.AUDIO_MPEG -> "MP3"
    else -> null
}

@UnstableApi
internal fun observedAudioFormat(player: Player, source: PreparedAudioSource?): ActiveAudioFormat? {
    val item = player.currentMediaItem ?: return null
    if (player.playerError != null || player.playbackState == Player.STATE_IDLE ||
        player.playbackState == Player.STATE_ENDED) return null
    if (source == null) return null
    val format = player.currentTracks.groups.asSequence()
        .filter { it.type == C.TRACK_TYPE_AUDIO }
        .flatMap { group -> (0 until group.length).asSequence().filter { group.isTrackSelected(it) }.map { group.getTrackFormat(it) } }
        .firstOrNull() ?: return null
    val header=if(format.sampleMimeType==MimeTypes.AUDIO_FLAC || format.sampleMimeType=="audio/x-flac")
        format.initializationData.firstNotNullOfOrNull(::parseFlacStreamInfo) else null
    return activeAudioFormat(item.mediaId, source, format.sampleMimeType, format.averageBitrate,
        format.sampleRate,format.channelCount,player.duration,header)
}

internal fun activeAudioFormat(id:String, source:PreparedAudioSource, mime:String?, bitrate:Int, sampleRate:Int,channelCount:Int=-1,durationMs:Long?=null,header:FlacStreamInfo?=null):ActiveAudioFormat? {
    val codec = audioCodec(mime) ?: return null
    if (source.origin == PlaybackOrigin.MONOCHROME && codec != "FLAC") return null
    val snapshot=source.flacMetadata?.snapshot
    val info=if(codec=="FLAC") header ?: snapshot?.info else null
    val rate=sampleRate.takeIf { it>0 } ?: info?.sampleRateHz ?: source.sampleRateHz?.takeIf{it>0}
    val channels=channelCount.takeIf { it>0 } ?: info?.channels ?: source.channels?.takeIf{it>0}
    val depth=info?.bitDepth
    val pcm=if(codec=="FLAC" && rate!=null && channels!=null && depth!=null)
        kotlin.math.round(rate.toDouble()*channels*depth/1000).toInt() else null
    val compressed=if(codec=="FLAC")compressedFlacKbps(snapshot?.totalBytes,info,durationMs) else null
    val kbps=compressed ?: bitrate.takeIf { it>0 }?.let { ((it.toLong()+500)/1000).toInt() }
        ?: source.bitrateKbps?.takeIf { it>0 }
    return ActiveAudioFormat(id,source.origin,codec,kbps,rate,depth,channels,pcm,compressed!=null,source.selection,source.itag)
}
