package `in`.nishantapps.vesper.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlin.math.max

internal fun bufferingPreferences(context:Context)=context.getSharedPreferences("network_buffering",Context.MODE_PRIVATE)
internal const val ADAPTIVE_BUFFERING_KEY="adaptive"

internal enum class BufferConnection { OFFLINE, CONSTRAINED, BALANCED, FAST }
internal data class BufferNetwork(
    val connected:Boolean=true,val validated:Boolean=false,val metered:Boolean=true,
    val measuredBps:Long?=null,val sampleAtMs:Long=0L,val generation:Long=0L
)
internal data class BufferProfile(val minMs:Int,val maxMs:Int,val startMs:Int,val resumeMs:Int,val preloadMs:Int)
internal data class BufferMedia(val remote:Boolean,val bitrateBps:Long?=null,val live:Boolean=false)

internal object NetworkBufferPolicy {
    const val SAMPLE_LIFETIME_MS=60_000L
    const val UNKNOWN_AUDIO_BPS=1_500_000L
    // Two nominal two-second parts of playable audio (not encoded byte ranges).
    const val STARTUP_BUFFER_MS=2*2_000
    val primaryBaseline=BufferProfile(15_000,30_000,1_000,2_000,10_000)
    val secondaryBaseline=BufferProfile(8_000,16_000,750,1_500,0)
    fun connection(network:BufferNetwork,bitrateBps:Long?,speed:Float,now:Long):BufferConnection {
        if(!network.connected)return BufferConnection.OFFLINE
        if(!network.validated)return BufferConnection.CONSTRAINED
        val measured=network.measuredBps?.takeIf{it>0 && now-network.sampleAtMs in 0..SAMPLE_LIFETIME_MS}
            ?: return BufferConnection.BALANCED
        val required=(bitrateBps?.takeIf{it>0} ?: UNKNOWN_AUDIO_BPS).coerceIn(32_000,30_000_000)
            .toDouble()*speed.coerceIn(.5f,3f)
        return when {
            measured < required*1.5 -> BufferConnection.CONSTRAINED
            !network.metered && measured>=max(2_000_000.0,required*4) -> BufferConnection.FAST
            else -> BufferConnection.BALANCED
        }
    }
    fun profile(network:BufferNetwork,media:BufferMedia,speed:Float,now:Long,
                secondary:Boolean=false,enabled:Boolean=true):BufferProfile {
        val base=if(secondary)secondaryBaseline else primaryBaseline
        if(!enabled || !media.remote || media.live)return base
        val connection=connection(network,media.bitrateBps,speed,now)
        val target=when(connection) {
            // Continue loading the audible source; reconnect/retry is a separate feature.
            // Do not delay already buffered playback just because the network is offline.
            BufferConnection.OFFLINE -> base.copy(preloadMs=0)
            BufferConnection.CONSTRAINED -> if(secondary)BufferProfile(12_000,24_000,1_250,3_000,0)
                else BufferProfile(30_000,60_000,1_750,5_000,0)
            BufferConnection.BALANCED -> if(secondary)BufferProfile(10_000,20_000,750,2_000,0)
                else BufferProfile(20_000,40_000,1_000,3_000,if(network.metered)2_000 else 5_000)
            BufferConnection.FAST -> base
        }
        // Do not slow down local playback, offline cached audio or muted crossfade decks.
        if(secondary || connection==BufferConnection.OFFLINE)return target
        return target.copy(startMs=maxOf(target.startMs,STARTUP_BUFFER_MS),
            resumeMs=maxOf(target.resumeMs,STARTUP_BUFFER_MS))
    }
    // Fast reaction to congestion; slower recovery avoids oscillation.
    fun smooth(previous:Long?,sample:Long):Long {
        val next=sample.coerceIn(32_000,200_000_000)
        return if(previous==null || next<=previous)next else previous+(next-previous)/4
    }
    fun continueLoading(profile:BufferProfile,bufferUs:Long,speed:Float,wasLoading:Boolean,
                        bytesAllocated:Int,softLimitBytes:Int):Boolean {
        val safeSpeed=speed.coerceIn(.5f,3f).toDouble()
        val buffered=bufferUs.coerceAtLeast(0)
        val minimum=minOf(profile.maxMs*1000L,(profile.minMs*1000L*max(1.0,safeSpeed)).toLong())
        val maxUs=profile.maxMs*1000L
        // Soft byte ceiling; never prevent reaching a usable playback buffer.
        if(bytesAllocated>=softLimitBytes && buffered>=profile.resumeMs*1000L*safeSpeed)return false
        return when {
            buffered<minimum -> true
            buffered>=maxUs -> false
            else -> wasLoading
        }
    }
    fun start(profile:BufferProfile,bufferUs:Long,speed:Float,rebuffering:Boolean):Boolean {
        val threshold=if(rebuffering)profile.resumeMs else profile.startMs
        return bufferUs>=threshold*1000L*speed.coerceIn(.5f,3f).toDouble()
    }
}

/** Observe the default route and actual upstream read samples. Do not run
 * speed tests, poll the network, change the selected codec, or retain SSIDs. */
@UnstableApi
internal class BufferNetworkMonitor(context:Context,private val changed:()->Unit={}) {
    private val app=context.applicationContext
    private val handler=Handler(Looper.getMainLooper())
    private val connectivity=app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val bandwidthMeter=DefaultBandwidthMeter.getSingletonInstance(app)
    @Volatile var snapshot=BufferNetwork()
        private set
    @Volatile var enabled=bufferingPreferences(app).getBoolean(ADAPTIVE_BUFFERING_KEY,true)
        private set
    @Volatile var saver=DataSaverPolicy.read(app)
        private set
    val savingData:Boolean get()=saver.active(snapshot.metered)
    private val prefs=bufferingPreferences(app)
    private var route:Network?=null
    private var registered=false
    private var closed=false
    private val callback=object:ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network:Network)=scheduleRefresh()
        override fun onLost(network:Network)=scheduleRefresh()
        override fun onCapabilitiesChanged(network:Network,capabilities:NetworkCapabilities)=scheduleRefresh()
    }
    private fun scheduleRefresh(){handler.post{if(!closed)refresh()}}
    private val preferenceListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(key==ADAPTIVE_BUFFERING_KEY || key==DATA_SAVER_KEY || key==DATA_SAVER_LOW_KEY || key==NETWORK_RECOVERY_KEY)handler.post {
            if(!closed){enabled=prefs.getBoolean(ADAPTIVE_BUFFERING_KEY,true);saver=DataSaverPolicy.read(app);changed()}
        }
    }
    private fun sample(generation:Long,bytes:Long,readNanos:Long) {
        if(bytes<=0 || readNanos<=0)return
        val raw=(bytes.toDouble()*8_000_000_000.0/readNanos).coerceIn(32_000.0,200_000_000.0).toLong()
        val sampleTime=SystemClock.elapsedRealtime()
        handler.post {
            val old=snapshot
            if(closed || !enabled || !old.connected || !old.validated || old.generation!=generation)return@post
            val previous=old.measuredBps?.takeIf{sampleTime-old.sampleAtMs in 0..NetworkBufferPolicy.SAMPLE_LIFETIME_MS}
            snapshot=old.copy(measuredBps=NetworkBufferPolicy.smooth(previous,raw),sampleAtMs=sampleTime)
            changed()
        }
    }
    fun observe(source:DataSource):DataSource = object:DataSource by source {
        private var generation=0L
        private var bytes=0L
        private var nanos=0L
        override fun getResponseHeaders():Map<String,List<String>> = source.responseHeaders
        override fun open(dataSpec:DataSpec):Long {
            bytes=0L;nanos=0L;generation=snapshot.generation
            return source.open(dataSpec)
        }
        override fun read(buffer:ByteArray,offset:Int,length:Int):Int {
            val current=snapshot.generation
            if(!enabled || generation!=current){bytes=0L;nanos=0L;return source.read(buffer,offset,length)}
            val start=SystemClock.elapsedRealtimeNanos()
            val count=source.read(buffer,offset,length)
            if(count>0 && generation==snapshot.generation) {
                bytes+=count
                nanos+=(SystemClock.elapsedRealtimeNanos()-start).coerceAtLeast(1L)
                // Active read time excludes player pacing and idle buffer time.
                if(bytes>=131_072 && (nanos>=100_000_000L || bytes>=1_048_576) ||
                    bytes>=16_384 && nanos>=500_000_000L) {
                    sample(generation,bytes,nanos);bytes=0L;nanos=0L
                }
            }
            return count
        }
        override fun close() {
            try{source.close()}finally{
                if(enabled && bytes>=32_768 && nanos>=100_000_000L)sample(generation,bytes,nanos)
                bytes=0L;nanos=0L
            }
        }
    }
    fun start() {
        refresh()
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        registered=runCatching{connectivity.registerDefaultNetworkCallback(callback)}.isSuccess
    }
    private fun refresh() {
        val next=runCatching {
            val network=connectivity.activeNetwork
            val caps=connectivity.getNetworkCapabilities(network)
            val connected=network!=null && caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true
            val validated=caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
            val metered=caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)!=true
            val old=snapshot
            val reset=route!=network || old.validated!=validated || old.connected!=connected || old.metered!=metered
            if(reset)route=network
            BufferNetwork(connected,validated,metered,if(reset)null else old.measuredBps,
                if(reset)0 else old.sampleAtMs,if(reset)old.generation+1 else old.generation)
        }.getOrElse{BufferNetwork()}
        if(next!=snapshot){snapshot=next;changed()}
    }
    fun close() {
        closed=true
        if(registered)runCatching{connectivity.unregisterNetworkCallback(callback)}
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        handler.removeCallbacksAndMessages(null)
    }
}

@UnstableApi
internal fun bufferMedia(item:MediaItem,source:PreparedAudioSource?):BufferMedia {
    val scheme=item.localConfiguration?.uri?.scheme
    val remote=source?.origin!=PlaybackOrigin.LOCAL &&
        (scheme=="vesper-yt" || scheme=="http" || scheme=="https")
    val bitrate=source?.bitrateKbps?.takeIf{it>0}?.toLong()?.times(1000)
    return BufferMedia(remote,bitrate)
}

/** One instance per decoder. Media3 retains its allocator, track lifecycle and
 * normal local/live loading behavior; only remote on-demand thresholds vary. */
@UnstableApi
internal class NetworkAwareLoadControl(
    private val network:()->BufferNetwork,
    private val enabled:()->Boolean={true},
    private val secondary:Boolean=false,
    private val sourceInfo:(MediaItem)->PreparedAudioSource?={null},
    private val now:()->Long=SystemClock::elapsedRealtime,
    private val savingData:()->Boolean={false}
):DefaultLoadControl(
    DefaultAllocator(true,C.DEFAULT_BUFFER_SEGMENT_SIZE),
    if(secondary)8_000 else 15_000,if(secondary)16_000 else 30_000,
    if(secondary)750 else 1_000,if(secondary)1_500 else 2_000,
    C.LENGTH_UNSET,true,0,false
) {
    private var loading=true
    private var lastProfile:BufferProfile?=null
    private data class ProfileKey(val period:MediaSource.MediaPeriodId,val generation:Long,
        val enabled:Boolean,val remote:Boolean,val live:Boolean)
    private val stableProfile=StablePlaybackTarget<ProfileKey,BufferProfile>()
    private var canPreload=false
    private var speed=1f
    private val rates=LinkedHashMap<MediaSource.MediaPeriodId,Long>()
    private val period=Timeline.Period()
    private val window=Timeline.Window()
    private fun resetPolicy(){loading=true;canPreload=false;speed=1f;rates.clear();lastProfile=null;stableProfile.reset()}
    override fun onPrepared(playerId:PlayerId){super.onPrepared(playerId);resetPolicy()}
    override fun onStopped(playerId:PlayerId){super.onStopped(playerId);resetPolicy()}
    override fun onReleased(playerId:PlayerId){super.onReleased(playerId);resetPolicy()}
    override fun onTracksSelected(parameters:LoadControl.Parameters,trackGroups:TrackGroupArray,selections:Array<out ExoTrackSelection?>) {
        super.onTracksSelected(parameters,trackGroups,selections)
        val bitrate=selections.asSequence().filterNotNull().map{it.selectedFormat}
            .filter{it.sampleMimeType?.startsWith("audio/")==true}
            .map{maxOf(it.averageBitrate,it.peakBitrate)}.filter{it>0}.maxOrNull()
        if(bitrate!=null)rates[parameters.mediaPeriodId]=bitrate.toLong()
        else rates.remove(parameters.mediaPeriodId)
        while(rates.size>12)rates.remove(rates.keys.first())
    }
    private fun media(timeline:Timeline,id:MediaSource.MediaPeriodId):BufferMedia {
        val index=timeline.getIndexOfPeriod(id.periodUid)
        if(index<0)return BufferMedia(false)
        timeline.getPeriod(index,period)
        timeline.getWindow(period.windowIndex,window)
        val source=sourceInfo(window.mediaItem)
        val media=bufferMedia(window.mediaItem,source)
        return media.copy(bitrateBps=rates[id] ?: media.bitrateBps,live=window.isLive)
    }
    private fun profile(media:BufferMedia,speed:Float)=NetworkBufferPolicy.profile(network(),media,speed,now(),secondary,enabled())
    private fun activeProfile(media:BufferMedia,id:MediaSource.MediaPeriodId,speed:Float):BufferProfile {
        val route=network()
        val enabledNow=enabled()
        val time=now()
        val target=NetworkBufferPolicy.profile(route,media,speed,time,secondary,enabledNow)
        return stableProfile.update(ProfileKey(id,route.generation,enabledNow,media.remote,media.live),
            target,time,immediate=!route.connected || !route.validated || !enabledNow || !media.remote || media.live)
    }
    override fun shouldContinueLoading(parameters:LoadControl.Parameters):Boolean {
        // Keep DefaultLoadControl's lifecycle/loading state current for local
        // playback, while using our own hysteresis for the adaptive branch.
        val baseline=super.shouldContinueLoading(parameters)
        speed=parameters.playbackSpeed
        val media=media(parameters.timeline,parameters.mediaPeriodId)
        val target=activeProfile(media,parameters.mediaPeriodId,speed)
        if(target!=lastProfile) {
            lastProfile=target
            debugPlayback("buffer_profile deck="+(if(secondary)"secondary" else "primary")+
                " min_ms="+target.minMs+" max_ms="+target.maxMs+" resume_ms="+target.resumeMs)
        }
        loading=if(enabled() && media.remote && !media.live)
            NetworkBufferPolicy.continueLoading(target,parameters.bufferedDurationUs,speed,loading,
                allocator.totalBytesAllocated,if(secondary)8*1024*1024 else 16*1024*1024)
            else baseline
        canPreload=!loading && parameters.bufferedDurationUs>=target.resumeMs*1000L*speed
        return loading
    }
    override fun shouldStartPlayback(parameters:LoadControl.Parameters):Boolean {
        val media=media(parameters.timeline,parameters.mediaPeriodId)
        if(!enabled() || !media.remote || media.live || parameters.targetLiveOffsetUs!=C.TIME_UNSET)
            return super.shouldStartPlayback(parameters)
        return NetworkBufferPolicy.start(activeProfile(media,parameters.mediaPeriodId,parameters.playbackSpeed),
            parameters.bufferedDurationUs,parameters.playbackSpeed,parameters.rebuffering)
    }
    override fun shouldContinuePreloading(timeline:Timeline,mediaPeriodId:MediaSource.MediaPeriodId,bufferedDurationUs:Long):Boolean {
        val media=media(timeline,mediaPeriodId)
        if(PlaybackWorkPriority.videoActive.value || PlaybackQualitySelection.busy.value ||
            (media.remote && savingData()))return false
        if(!enabled())return super.shouldContinuePreloading(timeline,mediaPeriodId,bufferedDurationUs)
        if(secondary || bufferedDurationUs==C.TIME_END_OF_SOURCE)return false
        if(!media.remote || media.live)return super.shouldContinuePreloading(timeline,mediaPeriodId,bufferedDurationUs)
        if(!canPreload)return false
        val target=profile(media,speed)
        return target.preloadMs>0 && bufferedDurationUs<target.preloadMs*1000L &&
            allocator.totalBytesAllocated<16*1024*1024
    }
}
