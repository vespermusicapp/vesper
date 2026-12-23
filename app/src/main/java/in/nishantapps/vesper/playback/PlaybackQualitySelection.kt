package `in`.nishantapps.vesper.playback

import com.metrolist.innertubex.extraction.AudioQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import `in`.nishantapps.vesper.data.downloads.codecLabel

internal enum class StreamChoice(val quality:AudioQuality?) {
    SMALL(AudioQuality.LOW), LARGE(AudioQuality.HIGH), AAC(AudioQuality.MP4), LOSSLESS(null)
}
/** Unique per decoder, while keeping the explicitly requested source immutable. */
internal class StreamChoiceTag(val choice:StreamChoice,val recoveryFrom:RecoveryStreamFormat?=null)

/** A downgrade applies only to the failed queue entry, never to the saved quality preference.
 * The replacement must be resolved as a new media source, not spliced at an encoded byte offset. */
internal data class RecoveryStreamFormat(val previousQuality:AudioQuality,val bitrateKbps:Int?,
    val itag:Int?,val lossless:Boolean,val requireDifferentFormat:Boolean=false) {
    fun accepts(candidate:RemoteAudioStream):Boolean {
        if(lossless)return true // the existing streaming provider supplies lossy audio
        if(itag!=null && candidate.itag==itag)return false
        val previous=bitrateKbps?.takeIf{it>0}
        if(previous!=null)return candidate.bitrateKbps in 1 until previous
        // At preparation time the original format may not have been discovered yet.
        return true
    }
}
internal fun recoveryStreamChoice(source:PreparedAudioSource?,requested:AudioQuality,
    existing:StreamChoiceTag?,requireDifferentFormat:Boolean=false):StreamChoiceTag? {
    if(source?.origin==PlaybackOrigin.LOCAL || existing?.recoveryFrom!=null)return null
    val lossless=source?.origin==PlaybackOrigin.MONOCHROME || existing?.choice==StreamChoice.LOSSLESS
    val original=source?.selection ?: existing?.choice?.quality ?: requested
    if(!lossless && original==AudioQuality.LOW)return null
    return StreamChoiceTag(StreamChoice.SMALL,RecoveryStreamFormat(original,source?.bitrateKbps,
        source?.itag,lossless,requireDifferentFormat))
}
internal data class StreamOption(val choice:StreamChoice,val codec:String,val kbps:Int?=null,val itag:Int?=null,val sampleRateHz:Int?=null,val channels:Int?=null) {
    val label get()=listOfNotNull(codec,kbps?.let{"$it kbps"}).joinToString(" · ")
    val sampleRateLabel get()=sampleRateHz?.takeIf{it>0}?.let {
        val fraction=(it%1000).toString().padStart(3,'0').trimEnd('0')
        "${it/1000}"+(if(fraction.isEmpty())"" else ".$fraction")+" kHz"
    }
    fun matches(active:ActiveAudioFormat):Boolean =
        if(choice==StreamChoice.LOSSLESS)active.origin==PlaybackOrigin.MONOCHROME && active.codec=="FLAC"
        else active.origin==PlaybackOrigin.YOUTUBE && active.codec==codec &&
            (itag?.let{it==active.itag} ?: (active.selection==choice.quality &&
                (kbps==null || active.bitrateKbps==kbps)))
}
internal fun streamOption(choice:StreamChoice,stream:RemoteAudioStream):StreamOption? {
    if(choice==StreamChoice.LOSSLESS || stream.transport==AudioTransport.HLS)return null
    val codec=codecLabel((stream.reportedAudioMime ?: stream.mimeType).orEmpty())
    if(codec !in setOf("Opus","AAC","Vorbis","MP3") || stream.bitrateKbps<=0)return null
    return StreamOption(choice,codec,stream.bitrateKbps,stream.itag,stream.sampleRateHz,stream.channelCount)
}
internal fun distinctStreamOptions(options:List<StreamOption>):List<StreamOption> =
    options.distinctBy{it.codec to (it.itag?.let{tag->"itag:$tag"} ?: "bitrate:${it.kbps}")}.sortedByDescending{it.kbps ?: 0}

internal data class StreamOptionsState(val trackId:String?=null,val options:List<StreamOption> = emptyList(),
    val loading:Boolean=false,val losslessAvailable:Boolean=false)
internal data class StreamChangeRequest(val trackId:String,val option:StreamOption,val nonce:Any=Any())
internal object PlaybackQualitySelection {
    val requestedTrack=MutableStateFlow<String?>(null)
    private val _options=MutableStateFlow(StreamOptionsState())
    val options=_options.asStateFlow()
    private val _request=MutableStateFlow<StreamChangeRequest?>(null)
    val request=_request.asStateFlow()
    private val _busy=MutableStateFlow(false)
    val busy=_busy.asStateFlow()
    private val _message=MutableStateFlow<String?>(null)
    val message=_message.asStateFlow()
    fun publishOptions(value:StreamOptionsState){_options.value=value}
    fun choose(trackId:String,option:StreamOption) {
        if(_busy.value)return
        _message.value=null
        _request.value=StreamChangeRequest(trackId,option)
    }
    fun consume(request:StreamChangeRequest){if(_request.value==request)_request.value=null}
    fun setBusy(value:Boolean){_busy.value=value}
    fun report(value:String?){_message.value=value}
}
