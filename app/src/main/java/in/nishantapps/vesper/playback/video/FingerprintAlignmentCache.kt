package `in`.nishantapps.vesper.playback.video

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest

private const val CACHE_LIMIT=160
private const val ANCHOR_LIMIT=128
private const val MAX_DURATION_MS=7_200_000L
private val digestPattern=Regex("[0-9a-f]{64}")

/** Hash identity fields; never persist a URI, token, title, lyrics or decoded music. */
internal fun fingerprintCacheKey(vararg identity:String):String {
    val md=MessageDigest.getInstance("SHA-256")
    for(part in listOf("vesper-fingerprint-v2")+identity) {
        val bytes=part.toByteArray(Charsets.UTF_8)
        md.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
        md.update(0.toByte())
        md.update(bytes)
    }
    return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
}

internal fun encodeFingerprintCache(entries:Map<String,AudioVideoAlignment>):String =
    entries.entries.toList().takeLast(CACHE_LIMIT).joinToString("\n") { (key,value) ->
        key+";"+value.anchors.take(ANCHOR_LIMIT).joinToString("|") {
            "${it.audioMs},${it.videoMs},${it.confidence}"
        }
    }

internal fun decodeFingerprintCache(raw:String):LinkedHashMap<String,AudioVideoAlignment> {
    val result=linkedMapOf<String,AudioVideoAlignment>()
    if(raw.length>2_000_000)return result
    for(line in raw.lineSequence().filter{it.isNotBlank()}.take(CACHE_LIMIT)) {
        val fields=line.split(';',limit=2)
        if(fields.size!=2 || !fields[0].matches(digestPattern))continue
        val points=fields[1].split('|')
        if(points.size !in 1..ANCHOR_LIMIT)continue
        val anchors=points.mapNotNull { point ->
            val values=point.split(',')
            if(values.size!=3)return@mapNotNull null
            val a=values[0].toLongOrNull() ?: return@mapNotNull null
            val v=values[1].toLongOrNull() ?: return@mapNotNull null
            val c=values[2].toDoubleOrNull() ?: return@mapNotNull null
            if(a !in 0..MAX_DURATION_MS || v !in 0..MAX_DURATION_MS ||
                !c.isFinite() || c !in .76..1.01)return@mapNotNull null
            FingerprintAnchor(a,v,c)
        }
        if(anchors.size!=points.size || anchors.zipWithNext().any{(a,b)->a.audioMs>=b.audioMs || a.videoMs>=b.videoMs})continue
        result[fields[0]]=AudioVideoAlignment(anchors)
    }
    return result
}

/** Device-only bounded cache of verified timestamp anchors, excluded from Android backup. IO thread. */
internal class FingerprintAlignmentCache(context:Context) {
    private val file=AtomicFile(File(context.noBackupFilesDir,"video_fingerprint_anchors_v2"))
    private val entries:LinkedHashMap<String,AudioVideoAlignment> by lazy {
        runCatching {
            if(file.baseFile.length()>2_000_000L)linkedMapOf()
            else decodeFingerprintCache(file.readFully().toString(Charsets.UTF_8))
        }.getOrElse{linkedMapOf()}
    }
    @Synchronized fun read(key:String):AudioVideoAlignment? =
        entries.remove(key)?.also { entries[key]=it }
    @Synchronized fun remember(key:String,value:AudioVideoAlignment) {
        if(!key.matches(digestPattern))return
        entries.remove(key)
        entries[key]=value
        while(entries.size>CACHE_LIMIT)entries.remove(entries.keys.first())
        runCatching {
            val stream=file.startWrite()
            try {
                stream.write(encodeFingerprintCache(entries).toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch(error:Exception) {
                file.failWrite(stream)
                throw error
            }
        }
    }
}

internal fun needsFingerprintLandmark(alignment:AudioVideoAlignment?,at:Long,length:Long):Boolean {
    val center=at+length/2
    return alignment?.anchors?.none{kotlin.math.abs(it.audioMs-center)<=length/2+2_000L}!=false
}
