package `in`.nishantapps.vesper.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import kotlin.math.roundToInt

internal data class FlacStreamInfo(
    val sampleRateHz:Int, val channels:Int, val bitDepth:Int, val totalSamples:Long
) {
    val pcmBitrateKbps:Int get() = (sampleRateHz.toDouble()*channels*bitDepth/1000).roundToInt()
}

/** Native FLAC marker and the mandatory 34-byte STREAMINFO block. */
internal fun parseFlacStreamInfo(bytes:ByteArray):FlacStreamInfo? {
    if(bytes.size<42 || !bytes.copyOfRange(0,4).contentEquals(byteArrayOf(0x66,0x4c,0x61,0x43)))return null
    fun u(i:Int)=bytes[i].toInt() and 255
    if(u(4) and 127 != 0 || ((u(5) shl 16) or (u(6) shl 8) or u(7))!=34)return null
    val rate=(u(18) shl 12) or (u(19) shl 4) or (u(20) shr 4)
    val channels=((u(20) shr 1) and 7)+1
    val depth=(((u(20) and 1) shl 4) or (u(21) shr 4))+1
    var samples=(u(21) and 15).toLong()
    for(i in 22..25)samples=(samples shl 8) or u(i).toLong()
    if(rate !in 1..655350 || depth !in 4..32)return null
    return FlacStreamInfo(rate,channels,depth,samples)
}

/** Range responses report the whole object in Content-Range, not Content-Length. */
internal fun flacObjectLength(range:String?,contentLength:Long?,fullResponse:Boolean):Long? {
    if(range!=null) {
        val match=Regex("""bytes (\d+)-(\d+)/(\d+)""",RegexOption.IGNORE_CASE).matchEntire(range.trim()) ?: return null
        val start=match.groupValues[1].toLongOrNull() ?: return null
        val end=match.groupValues[2].toLongOrNull() ?: return null
        val total=match.groupValues[3].toLongOrNull() ?: return null
        return total.takeIf { start<=end && end<it }
    }
    return contentLength?.takeIf { fullResponse && it>0 }
}

internal fun compressedFlacKbps(bytes:Long?,info:FlacStreamInfo?,durationMs:Long?):Int? {
    val length=bytes?.takeIf { it>0 } ?: return null
    val seconds=info?.takeIf { it.totalSamples>0 }?.let { it.totalSamples.toDouble()/it.sampleRateHz }
        ?: durationMs?.takeIf { it>0 }?.let { it/1000.0 } ?: return null
    val value=length.toDouble()*8/seconds/1000
    return value.takeIf { it.isFinite() && it>=.5 && it<=Int.MAX_VALUE }?.roundToInt()
}

internal data class FlacMetadataSnapshot(val info:FlacStreamInfo?=null,val totalBytes:Long?=null)

/** One holder per prepared source, shared by the loader and the playback observer. */
internal class FlacMetadata(initial:FlacMetadataSnapshot=FlacMetadataSnapshot()) {
    @Volatile var snapshot=initial
        private set
    @Synchronized fun update(info:FlacStreamInfo?=null,totalBytes:Long?=null) {
        snapshot=FlacMetadataSnapshot(info ?: snapshot.info,totalBytes ?: snapshot.totalBytes)
    }
}

/** Observe only bytes that Media3 is already reading. No extra request or buffering of the song. */
@UnstableApi
internal class FlacMetadataDataSource(private val upstream:DataSource,private val metadata:FlacMetadata):DataSource by upstream {
    private val prefix=ByteArray(42)
    private var collected=0
    private var collecting=false
    override fun open(dataSpec:DataSpec):Long {
        collected=0
        collecting=dataSpec.position==0L
        val length=upstream.open(dataSpec)
        val headers=upstream.responseHeaders
        fun header(key:String)=headers.entries.firstOrNull { it.key.equals(key,true) }?.value?.firstOrNull()
        if(header("Content-Encoding").let { it==null || it.equals("identity",true) }) {
            val total=flacObjectLength(header("Content-Range"),header("Content-Length")?.toLongOrNull(),
                dataSpec.position==0L && dataSpec.length<0)
            metadata.update(totalBytes=total)
        }
        return length
    }
    override fun read(buffer:ByteArray,offset:Int,length:Int):Int {
        val n=upstream.read(buffer,offset,length)
        if(collecting && n>0) {
            val count=minOf(n,prefix.size-collected)
            buffer.copyInto(prefix,collected,offset,offset+count)
            collected+=count
            if(collected==prefix.size) {
                collecting=false
                parseFlacStreamInfo(prefix)?.let { metadata.update(info=it) }
            }
        }
        return n
    }
}
