package `in`.nishantapps.vesper.playback.video

import kotlin.math.*

internal const val FINGERPRINT_FRAME_MS=100L
private const val SAMPLE_RATE=8_000
private const val FRAME_SAMPLES=800
private const val FFT_SIZE=1024
private val EDGES=intArrayOf(3,5,8,12,16,22,30,42,56,74,98,130,170,220,280,360,450)

internal data class FingerprintAnchor(val audioMs:Long,val videoMs:Long,val confidence:Double=1.0)

/** Small clock/tempo drift is continuous; a multi-second offset jump indicates an edit. */
internal fun hasFingerprintDiscontinuity(a:FingerprintAnchor,b:FingerprintAnchor):Boolean =
    abs((b.videoMs-b.audioMs)-(a.videoMs-a.audioMs))>maxOf(500L,(b.audioMs-a.audioMs)/50)


/** Song timestamps remain the authority for both line and word timing. */
internal class AudioVideoAlignment(anchors:List<FingerprintAnchor>) {
    val anchors=anchors.sortedBy{it.audioMs}.distinctBy{it.audioMs}.fold(mutableListOf<FingerprintAnchor>()){out,point->
        if(out.isEmpty() || point.videoMs>out.last().videoMs)out.add(point)
        out
    }.toList()
    init { require(this.anchors.isNotEmpty()) }
    fun audioToVideo(ms:Long):Long=map(ms,false)
    fun videoToAudio(ms:Long):Long=map(ms,true)
    fun refined(additional:List<FingerprintAnchor>)=AudioVideoAlignment(anchors+additional)
    fun discontinuities():List<Pair<FingerprintAnchor,FingerprintAnchor>> =
        anchors.zipWithNext().filter{(a,b)->hasFingerprintDiscontinuity(a,b)}
    private fun map(ms:Long,inverse:Boolean):Long {
        fun x(a:FingerprintAnchor)=if(inverse)a.videoMs else a.audioMs
        fun y(a:FingerprintAnchor)=if(inverse)a.audioMs else a.videoMs
        val first=anchors.first()
        val last=anchors.last()
        if(ms<=x(first))return ms+y(first)-x(first)
        if(ms>=x(last))return ms+y(last)-x(last)
        for(i in 1 until anchors.size) {
            val a=anchors[i-1];val b=anchors[i]
            if(ms<=x(b))return y(a)+((ms-x(a)).toDouble()*(y(b)-y(a))/(x(b)-x(a))).roundToLong()
        }
        return ms
    }
}

internal data class AudioFingerprint(val startMs:Long,val frames:List<FloatArray?>)

/** Resample timestamped PCM to a common rate; never save decoded music or send it off device. */
internal class FingerprintWindow(val startMs:Long,val lengthMs:Long) {
    private val samples=FloatArray((lengthMs*SAMPLE_RATE/1000).toInt())
    private val counts=IntArray(samples.size)
    private val startUs=startMs*1000
    private val endUs=(startMs+lengthMs)*1000
    init { require(lengthMs in 100..120_000) }
    @Volatile var availableFrames=0; private set
    @Synchronized fun add(presentationUs:Long,rate:Int,channels:Int,frames:Int,sample:(Int,Int)->Float):Boolean {
        if(rate<=0 || channels<=0)return false
        var done=false
        for(i in 0 until frames) {
            val at=presentationUs+i*1_000_000L/rate
            if(at>=endUs){done=true;break}
            if(at<startUs)continue
            val index=((at-startUs)*SAMPLE_RATE/1_000_000L).toInt()
            if(index !in samples.indices)continue
            var mono=0f
            for(c in 0 until channels)mono+=sample(i,c).takeIf{it.isFinite()} ?: 0f
            samples[index]+=mono/channels
            counts[index]++
        }
        val through=(presentationUs+frames*1_000_000L/rate-startUs).coerceAtLeast(0L)
        availableFrames=maxOf(availableFrames,(through/(FINGERPRINT_FRAME_MS*1000)).toInt().coerceAtMost(samples.size/FRAME_SAMPLES))
        return done
    }
    // Copy only completed samples under the decoder lock. FFT runs on a worker, not the sink.
    fun fingerprint(fromFrame:Int=0,toFrame:Int=samples.size/FRAME_SAMPLES):AudioFingerprint {
        val from=fromFrame.coerceIn(0,samples.size/FRAME_SAMPLES)
        val to=toFrame.coerceIn(from,samples.size/FRAME_SAMPLES)
        val (samples,counts)=synchronized(this) {
            samples.copyOfRange(from*FRAME_SAMPLES,to*FRAME_SAMPLES) to counts.copyOfRange(from*FRAME_SAMPLES,to*FRAME_SAMPLES)
        }
        val n=to-from
        val features=ArrayList<FloatArray?>(n)
        for(frame in 0 until n) {
            val start=frame*FRAME_SAMPLES
            if((start until start+FRAME_SAMPLES).count{counts[it]>0}<FRAME_SAMPLES*.75) {
                features.add(null);continue
            }
            val re=DoubleArray(FFT_SIZE)
            val im=DoubleArray(FFT_SIZE)
            var power=0.0
            for(i in 0 until FRAME_SAMPLES) {
                val index=start+i
                val sample=if(counts[index]>0)samples[index].toDouble()/counts[index] else 0.0
                power+=sample*sample
                re[i]=sample*(.5-.5*cos(2*PI*i/(FRAME_SAMPLES-1)))
            }
            if(power/FRAME_SAMPLES<1e-7) { features.add(null);continue }
            fft(re,im)
            val bands=FloatArray(EDGES.size-1)
            for(i in bands.indices) {
                var energy=0.0
                for(k in EDGES[i] until EDGES[i+1])energy+=re[k]*re[k]+im[k]*im[k]
                bands[i]=ln(1e-10+energy/(EDGES[i+1]-EDGES[i])).toFloat()
            }
            val mean=bands.average().toFloat()
            for(i in bands.indices)bands[i]-=mean
            features.add(unit(bands))
        }
        return AudioFingerprint(startMs+from*FINGERPRINT_FRAME_MS,features)
    }
    private fun fft(re:DoubleArray,im:DoubleArray) {
        var j=0
        for(i in 1 until FFT_SIZE) {
            var bit=FFT_SIZE shr 1
            while(j and bit!=0){j=j xor bit;bit=bit shr 1}
            j=j xor bit
            if(i<j){val t=re[i];re[i]=re[j];re[j]=t}
        }
        var length=2
        while(length<=FFT_SIZE) {
            val angle=-2*PI/length
            val stepRe=cos(angle);val stepIm=sin(angle)
            for(i in 0 until FFT_SIZE step length) {
                var wr=1.0;var wi=0.0
                for(k in 0 until length/2) {
                    val a=i+k;val b=a+length/2
                    val vr=re[b]*wr-im[b]*wi;val vi=re[b]*wi+im[b]*wr
                    re[b]=re[a]-vr;im[b]=im[a]-vi;re[a]+=vr;im[a]+=vi
                    val next=wr*stepRe-wi*stepIm;wi=wr*stepIm+wi*stepRe;wr=next
                }
            }
            length*=2
        }
    }
}

private fun unit(v:FloatArray):FloatArray? {
    val norm=sqrt(v.sumOf{(it*it).toDouble()})
    if(norm<1e-5)return null
    return FloatArray(v.size){(v[it]/norm).toFloat()}
}
private fun dot(a:FloatArray,b:FloatArray):Double=a.indices.sumOf{(a[it]*b[it]).toDouble()}
private fun changes(frames:List<FloatArray?>)=frames.mapIndexed{i,v->
    val old=frames.getOrNull(i-1)
    if(v==null || old==null)null else unit(FloatArray(v.size){v[it]-old[it]})
}

/**
 * Match several independent 8-second spectral/temporal landmarks, not file durations or titles.
 * Reject quiet or repeated ambiguous windows; retain only a consistent offset cluster.
 */
internal fun fingerprintMatches(song:AudioFingerprint,video:AudioFingerprint):List<FingerprintAnchor> {
    val window=80
    if(song.frames.size<window || video.frames.size<window)return emptyList()
    val aDelta=changes(song.frames);val bDelta=changes(video.frames)
    val candidates=mutableListOf<FingerprintAnchor>()
    val starts=(0..song.frames.size-window step 60).toMutableList()
    if(starts.last()!=song.frames.size-window)starts.add(song.frames.size-window)
    for(a in starts) {
        val scores=DoubleArray(video.frames.size-window+1){-1.0}
        for(b in scores.indices) {
            var shape=0.0;var evolution=0.0;var used=0;var changed=0
            for(i in 0 until window) {
                val x=song.frames[a+i] ?: continue
                val y=video.frames[b+i] ?: continue
                shape+=dot(x,y);used++
                val dx=aDelta[a+i];val dy=bDelta[b+i]
                if(i>0 && dx!=null && dy!=null) {evolution+=dot(dx,dy);changed++}
            }
            if(used>=window*.8 && changed>=window*.6)
                scores[b]=.70*shape/used+.30*evolution/changed
        }
        val best=scores.indices.maxByOrNull{scores[it]} ?: continue
        val score=scores[best]
        val alternative=scores.indices.filter{abs(it-best)>8}.maxOfOrNull{scores[it]} ?: -1.0
        if(score<.76 || score-alternative<.035)continue
        val center=window/2*FINGERPRINT_FRAME_MS
        candidates.add(FingerprintAnchor(song.startMs+a*FINGERPRINT_FRAME_MS+center,
            video.startMs+best*FINGERPRINT_FRAME_MS+center,score))
    }
    // Keep independent, confident offset clusters: a scene inserted in the middle can have two.
    // Use the strongest monotone chain rather than accepting a repeated chorus out of order.
    val supported=candidates.filter{p->
        p.confidence>=.86 || candidates.count{abs((it.videoMs-it.audioMs)-(p.videoMs-p.audioMs))<=400}>=2
    }.sortedBy{it.audioMs}
    if(supported.isEmpty())return emptyList()
    val scores=DoubleArray(supported.size){supported[it].confidence}
    val previous=IntArray(supported.size){-1}
    for(i in supported.indices)for(j in 0 until i) {
        if(supported[j].videoMs<supported[i].videoMs && supported[j].audioMs<supported[i].audioMs &&
            scores[j]+supported[i].confidence>scores[i]) {
            scores[i]=scores[j]+supported[i].confidence
            previous[i]=j
        }
    }
    var at=scores.indices.maxByOrNull{scores[it]} ?: return emptyList()
    val result=mutableListOf<FingerprintAnchor>()
    while(at>=0){result.add(supported[at]);at=previous[at]}
    return result.asReversed()
}
