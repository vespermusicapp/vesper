package `in`.nishantapps.vesper.playback.video

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.common.Tracks
import kotlinx.coroutines.delay
import `in`.nishantapps.vesper.core.diagnostics.ErrorReporter
import `in`.nishantapps.vesper.data.catalog.InnerTubeClient
import `in`.nishantapps.vesper.data.catalog.MusicVideoQuery
import `in`.nishantapps.vesper.data.catalog.MusicVideoStore
import `in`.nishantapps.vesper.data.catalog.rankMusicVideos
import `in`.nishantapps.vesper.playback.ValidatedHttpSource
import `in`.nishantapps.vesper.playback.dataSaverActive
import `in`.nishantapps.vesper.playback.meteredConnection
import `in`.nishantapps.vesper.playback.InnerTubeXAudioProvider
import `in`.nishantapps.vesper.playback.RemoteMediaSourceFactory
import `in`.nishantapps.vesper.playback.StreamChoiceTag
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.playback.debugPlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.os.SystemClock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import java.util.concurrent.atomic.AtomicReference

internal enum class MusicVideoPhase { CLOSED, LOADING, OPEN }

/**
 * Finds and plays the video of one song. It has its own player, so the queue, crossfade and audio
 * source of the playback service stay untouched while a video is open. Main thread only.
 */
@OptIn(UnstableApi::class)
internal class MusicVideoSession(
    private val app: Application,
    private val client: InnerTubeClient,
    private val scope: CoroutineScope,
    private val listener: Listener
) {
    interface Listener {
        /** Streams are ready: silence the song and return where the video should start. */
        fun onMusicVideoReady(durationMs: Long, alignment:AudioVideoAlignment?): Long
        fun onMusicVideoChanged()
        fun onMusicVideoEnded()
        fun onMusicVideoFailed(message: String)
    }

    var phase by mutableStateOf(MusicVideoPhase.CLOSED); private set
    var trackId by mutableStateOf<String?>(null); private set
    var aspectRatio by mutableFloatStateOf(16f / 9f); private set
    var videoResolution by mutableStateOf<String?>(null); private set
    var player by mutableStateOf<ExoPlayer?>(null); private set

    val isOpen get() = phase == MusicVideoPhase.OPEN
    val playing get() = player?.isPlaying == true
    val wantsToPlay get() = player?.playWhenReady == true
    val buffering get() = player?.let { it.playWhenReady && it.playbackState == Player.STATE_BUFFERING } == true
    val positionMs get() = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
    val durationMs get() = player?.duration?.takeIf { it > 0 } ?: streams?.durationMs ?: 0L

    private val store by lazy { MusicVideoStore(app) }
    private var job: Job? = null
    private var qualityWatch: Job? = null
    private var streams: MusicVideoStreams? = null
    var alignment by mutableStateOf<AudioVideoAlignment?>(null); private set
    var aligning by mutableStateOf(false); private set
    private val alignmentCache by lazy { FingerprintAlignmentCache(app) }
    private data class PreparationKey(val account:String,val track:String,val audioUri:String?,val choice:String?,val length:Long)
    private fun PreparationKey.liveKey()=LiveFingerprintKey(account,track,choice)
    private class Preparation(val key:PreparationKey,val createdAt:Long) {
        val streams=CompletableDeferred<MusicVideoStreams>()
        val promoted=CompletableDeferred<Unit>()
        val firstMatch=CompletableDeferred<Unit>()
        var task:Job?=null
        var alignment:AudioVideoAlignment?=null
        var analyzing=false
        var failed=false
    }
    private data class ResolvedVideo(val key:PreparationKey,val streams:MusicVideoStreams,val at:Long)
    private var resolvedVideo:ResolvedVideo?=null
    private var preparation:Preparation?=null
    private var lastWarmKey:PreparationKey?=null
    private var lastWarmAt=0L
    val videoId:String? get()=streams?.videoId
    fun audioPositionMs():Long?=alignment?.videoToAudio(positionMs)

    private fun key(song:MusicVideoQuery,reference:MediaItem?)=PreparationKey(
        playbackScope(app),song.trackId,reference?.localConfiguration?.uri?.toString(),
        (reference?.localConfiguration?.tag as? StreamChoiceTag)?.choice?.name,song.durationMs)
    private fun cancelPreparation() {
        val old=preparation
        preparation=null
        old?.task?.cancel()
        old?.let{LivePlaybackFingerprints.stop(it.key.liveKey())}
    }
    fun cancelPrewarm() {
        if(phase==MusicVideoPhase.CLOSED)cancelPreparation()
    }
    fun discardPrewarmForOtherTrack(id:String?) {
        if(phase!=MusicVideoPhase.CLOSED)return
        if(preparation?.key?.track!=id)cancelPreparation()
        if(resolvedVideo?.key?.track!=id)resolvedVideo=null
    }
    // Speculation is foreground-only and unmetered. The explicit video button
    // can promote this same in-flight work without starting another download.
    fun prewarm(song:MusicVideoQuery,reference:MediaItem?,audioPositionMs:Long=0L) {
        if(phase!=MusicVideoPhase.CLOSED || reference==null || song.durationMs<8_000L)return
        if(meteredConnection(app) || dataSaverActive(app)) {cancelPrewarm();return}
        val key=key(song,reference)
        if(preparation?.key==key)return
        val now=SystemClock.elapsedRealtime()
        if(lastWarmKey==key && now-lastWarmAt<90_000L)return
        lastWarmKey=key
        lastWarmAt=now
        prepare(song,reference,key,warm=true,audioPositionMs=audioPositionMs)
    }
    private fun current(p:Preparation)=preparation===p && playbackScope(app)==p.key.account
    private fun analyzingAllowed(p:Preparation)=current(p) && !dataSaverActive(app) &&
        (p.promoted.isCompleted || !meteredConnection(app))

    private fun publish(p:Preparation) {
        if(!current(p) || phase==MusicVideoPhase.CLOSED || trackId!=p.key.track)return
        alignment=p.alignment
        aligning=p.analyzing
        listener.onMusicVideoChanged()
    }

    private suspend fun rememberAlignment(p:Preparation,cacheKey:String,points:List<FingerprintAnchor>) {
        if(!current(p) || points.isEmpty())return
        val value=p.alignment?.refined(points) ?: AudioVideoAlignment(points)
        p.alignment=value
        debugPlayback("music_video_fingerprint_aligned anchors="+value.anchors.size)
        publish(p)
        // Publish immediately; persistence must not hold the UI or first-match gate.
        p.firstMatch.complete(Unit)
        withContext(Dispatchers.IO){alignmentCache.remember(cacheKey,value)}
    }

    fun open(song: MusicVideoQuery, speed: Float, reference:MediaItem?,audioPositionMs:Long=0L) {
        if(phase!=MusicVideoPhase.CLOSED)close()
        trackId=song.trackId
        phase=MusicVideoPhase.LOADING
        val request=key(song,reference)
        val p=preparation?.takeIf{
            it.key==request && !it.failed && SystemClock.elapsedRealtime()-it.createdAt<120_000L
        } ?: prepare(song,reference,request,warm=false,audioPositionMs=audioPositionMs)
        p.promoted.complete(Unit)
        job=scope.launch {
            try {
                val found=p.streams.await()
                if(!current(p) || trackId!=song.trackId)return@launch
                // A verified cached/prefetched mapping is immediately usable. For a
                // cold song, allow only a very short grace period, then start the video
                // and update its word timing when real landmarks arrive.
                if(p.alignment==null && p.analyzing)
                    withTimeoutOrNull(1_200L){p.firstMatch.await()}
                currentCoroutineContext().ensureActive()
                if(!current(p) || trackId!=song.trackId)return@launch
                alignment=p.alignment
                aligning=p.analyzing
                start(found,speed)
            } catch(cancel:CancellationException){throw cancel}
            catch(error:Exception){
                fail(error,(error as? MusicVideoUnavailable)?.message ?: "Could not load the music video. Check your connection.")
            }
        }
    }

    private fun prepare(song:MusicVideoQuery,reference:MediaItem?,key:PreparationKey,warm:Boolean,audioPositionMs:Long):Preparation {
        cancelPreparation()
        if(reference!=null && song.trackId.startsWith("yt-track-") && !dataSaverActive(app))
            LivePlaybackFingerprints.request(key.liveKey())
        val p=Preparation(key,SystemClock.elapsedRealtime())
        preparation=p
        p.task=scope.launch {
            try {
                // Let ordinary playback buffer first. A user pressing Video skips this delay.
                if(warm)withTimeoutOrNull(250L){p.promoted.await()}
                if(!current(p) || (warm && !p.promoted.isCompleted && meteredConnection(app))) {
                    p.failed=true
                    p.streams.completeExceptionally(MusicVideoUnavailable("Video preparation canceled."))
                    return@launch
                }
                // Signed URLs live only in RAM and have a short freshness window;
                // the permanently saved data are just hashed identities + timestamps.
                val found=resolvedVideo?.takeIf{it.key==key && SystemClock.elapsedRealtime()-it.at<120_000L}?.streams
                    ?: withContext(Dispatchers.IO){find(song)}.also{
                        if(current(p))resolvedVideo=ResolvedVideo(key,it,SystemClock.elapsedRealtime())
                    }
                currentCoroutineContext().ensureActive()
                if(!current(p))return@launch
                debugPlayback("music_video_resolved video_id="+found.videoId+
                    " background="+(warm && !p.promoted.isCompleted)+" duration_ms="+found.durationMs+
                    " available_resolutions="+found.formats.filter{it.isVideo}.map{minOf(it.width,it.height)}.filter{it>0}.distinct().sorted().joinToString(","))
                val cacheKey=fingerprintCacheKey(key.account,key.track,key.audioUri.orEmpty(),
                    key.choice.orEmpty(),key.length.toString(),found.videoId,found.durationMs.toString())
                p.alignment=withContext(Dispatchers.IO){alignmentCache.read(cacheKey)}
                val canAnalyze=reference!=null && song.durationMs>=8_000L && found.durationMs>=8_000L && analyzingAllowed(p)
                p.analyzing=canAnalyze
                p.streams.complete(found)
                if(p.alignment!=null) {
                    debugPlayback("music_video_fingerprint_cache_hit")
                    p.firstMatch.complete(Unit)
                    publish(p)
                }
                if(!canAnalyze){LivePlaybackFingerprints.stop(key.liveKey());return@launch}
                val source=checkNotNull(reference)
                if(p.alignment==null) {
                    // Reuse decoded PCM features when the normal audio player has a contiguous window.
                    // Otherwise decode only 7 seconds around the current listening position and match
                    // against the video incrementally, without waiting for its whole search range.
                    val reused=LivePlaybackFingerprints.recent(key.liveKey())
                    val at=reused?.startMs ?: ((audioPositionMs-2_000L).coerceIn(0L,(song.durationMs-7_000L).coerceAtLeast(0L))/100*100)
                    val length=reused?.let{it.frames.size*FINGERPRINT_FRAME_MS} ?: minOf(song.durationMs-at,7_000L)
                    val margin=(3_500L+abs(found.durationMs-song.durationMs)).coerceIn(3_500L,25_000L)
                    val videoStart=((at-margin).coerceIn(0L,(found.durationMs-5_000L).coerceAtLeast(0L))/100*100)
                    val videoEnd=(at+length+margin).coerceIn(videoStart,found.durationMs)
                    debugPlayback("music_video_fast_probe live_reused="+(reused!=null)+" audio_ms="+length+" video_ms="+(videoEnd-videoStart))
                    val matches=probeSafely(9_000L) {
                        if(length<5_000L || videoEnd-videoStart<5_000L)emptyList()
                        else probe(source,found,at,length,videoStart,videoEnd-videoStart,fast=true,live=reused)
                    }
                    if(!current(p))return@launch
                    rememberAlignment(p,cacheKey,matches)
                    p.firstMatch.complete(Unit)
                }
                LivePlaybackFingerprints.stop(key.liveKey())
                // At most one silent decoder pair before a video is requested.
                // Do not consume several large windows of bandwidth speculatively.
                if(!p.promoted.isCompleted) {
                    p.analyzing=false
                    p.promoted.await()
                    if(!analyzingAllowed(p))return@launch
                    p.analyzing=true
                    publish(p)
                }
                if(!analyzingAllowed(p))return@launch
                // Recover unusual video intros if the short initial search missed.
                if(p.alignment==null) {
                    val wider=probeSafely(18_000L){
                        probe(source,found,0L,minOf(song.durationMs,24_000L),0L,
                            minOf(found.durationMs,(44_000L+abs(found.durationMs-song.durationMs)).coerceAtMost(85_000L)))
                    }
                    if(!current(p))return@launch
                    rememberAlignment(p,cacheKey,wider)
                }
                val length=minOf(song.durationMs,18_000L)
                val starts=listOf((song.durationMs*.42).toLong(),(song.durationMs*.76).toLong())
                    .map{it.coerceIn(0L,(song.durationMs-length).coerceAtLeast(0L))/100*100}
                    .distinct().filter{it>=24_000L}
                for(at in starts) {
                    if(!analyzingAllowed(p))break
                    if(!needsFingerprintLandmark(p.alignment,at,length))continue
                    val mapped=p.alignment?.audioToVideo(at) ?: at
                    val margin=(14_000L+abs(found.durationMs-song.durationMs)).coerceAtMost(35_000L)
                    val videoStart=((mapped-margin).coerceIn(0L,(found.durationMs-8_000L).coerceAtLeast(0L))/100)*100
                    val videoEnd=(mapped+length+margin).coerceIn(videoStart,found.durationMs)
                    val videoLength=videoEnd-videoStart
                    if(videoLength<8_000L)continue
                    val extra=probeSafely(14_000L){probe(source,found,at,length,videoStart,videoLength)}
                    if(!current(p))return@launch
                    rememberAlignment(p,cacheKey,extra)
                }
                // Refine real edits, but progressively publish each verified map
                // while the video stays playable; never wait for all probes in the UI.
                val attempted=mutableSetOf<Long>()
                repeat(3) {
                    if(!analyzingAllowed(p))return@repeat
                    val gap=p.alignment?.discontinuities()?.filter{(a,b)->b.audioMs-a.audioMs>12_000L}
                        ?.sortedByDescending{(a,b)->b.audioMs-a.audioMs}
                        ?.firstOrNull{(a,b)->(a.audioMs+(b.audioMs-a.audioMs)/2-8_000L)/100*100 !in attempted}
                        ?: return@repeat
                    val (left,right)=gap
                    val at=((left.audioMs+(right.audioMs-left.audioMs)/2-8_000L)
                        .coerceIn(0L,(song.durationMs-16_000L).coerceAtLeast(0L))/100)*100
                    if(!attempted.add(at))return@repeat
                    val leftOffset=left.videoMs-left.audioMs
                    val rightOffset=right.videoMs-right.audioMs
                    val videoStart=((at+minOf(leftOffset,rightOffset)-6_000L).coerceAtLeast(0L)/100)*100
                    val videoEnd=(at+16_000L+maxOf(leftOffset,rightOffset)+6_000L).coerceAtMost(found.durationMs)
                    val videoLength=videoEnd-videoStart
                    if(videoLength !in 8_000L..120_000L)return@repeat
                    val extra=probeSafely(12_000L){probe(source,found,at,minOf(song.durationMs-at,16_000L),videoStart,videoLength)}
                    if(current(p))rememberAlignment(p,cacheKey,extra)
                }
            } catch(cancel:CancellationException) {
                if(!p.streams.isCompleted)p.streams.cancel(cancel)
                throw cancel
            } catch(error:Exception) {
                // A background lookup must never interrupt ordinary audio, and a
                // later refinement failure must never interrupt an already-open video.
                p.failed=true
                if(!p.streams.isCompleted)p.streams.completeExceptionally(error)
                else debugPlayback("music_video_fingerprint_unavailable")
            } finally {
                if(!p.streams.isCompleted)p.streams.completeExceptionally(MusicVideoUnavailable("Video preparation canceled."))
                p.analyzing=false
                p.firstMatch.complete(Unit)
                if(current(p))LivePlaybackFingerprints.stop(key.liveKey())
                publish(p)
            }
        }
        return p
    }

    /** Reuse the kept YouTube ID when there is one; otherwise search, and keep the first match that plays. */
    private suspend fun find(song: MusicVideoQuery): MusicVideoStreams {
        store.videoId(song.trackId)?.let { known ->
            debugPlayback("music_video_candidate video_id="+known+" source=remembered")
            try { return client.musicVideoStreams(known) }
            catch (_: MusicVideoUnavailable) {
                debugPlayback("music_video_candidate_unavailable video_id="+known+" source=remembered")
            }
        }
        currentCoroutineContext().ensureActive()
        var failure = MusicVideoUnavailable("No matching music video found.")
        for ((rank,match) in rankMusicVideos(song, client.searchVideos(song.searchText)).take(3).withIndex()) {
            currentCoroutineContext().ensureActive()
            debugPlayback("music_video_candidate video_id="+match.id+" source=search rank="+(rank+1))
            try {
                return client.musicVideoStreams(match.id).also { store.remember(song.trackId, match.id) }
            } catch (unavailable: MusicVideoUnavailable) {
                debugPlayback("music_video_candidate_unavailable video_id="+match.id+" source=search")
                failure = unavailable
            }
        }
        throw failure
    }

    private suspend fun probeSafely(timeoutMs:Long,block:suspend ()->List<FingerprintAnchor>):List<FingerprintAnchor> =
        try { withTimeoutOrNull(timeoutMs){block()} ?: emptyList() }
        catch(cancel:CancellationException){throw cancel}
        catch(_:Exception){debugPlayback("music_video_fingerprint_unavailable");emptyList()}

    private suspend fun probe(reference:MediaItem,found:MusicVideoStreams,audioStart:Long,audioLength:Long,
        videoStart:Long,videoLength:Long,fast:Boolean=false,live:AudioFingerprint?=null):List<FingerprintAnchor> {
        val provider=if(live==null)InnerTubeXAudioProvider(client) else null
        try {
            val started=SystemClock.elapsedRealtime()
            val audioReady=AtomicReference(live)
            val early=AtomicReference<List<FingerprintAnchor>>(emptyList())
            return coroutineScope {
                val audio=async {
                    if(live!=null)live else {
                        val http=DefaultHttpDataSource.Factory().setUserAgent(client.agent)
                            .setConnectTimeoutMs(10_000).setReadTimeoutMs(12_000)
                        val factory=RemoteMediaSourceFactory(app,checkNotNull(provider),
                            DefaultMediaSourceFactory(DefaultDataSource.Factory(app,http)),http)
                        captureFingerprint(app,factory.createMediaSource(reference),audioStart,audioLength).also{audioReady.set(it)}
                    }
                }
                val progress:(suspend (AudioFingerprint)->Boolean)?=if(fast) { partial ->
                    val ready=audioReady.get()
                    val points=if(ready!=null)indexedFingerprintMatches(ready,partial) else emptyList()
                    if(points.isNotEmpty())early.set(points)
                    points.isNotEmpty()
                } else null
                val video=async {
                    val (dash,hls)=videoSources(found)
                    try {captureFingerprint(app,checkNotNull(dash ?: hls),videoStart,videoLength,progress)}
                    catch(cancel:CancellationException){throw cancel}
                    catch(error:Exception){if(dash==null || hls==null)throw error
                        captureFingerprint(app,hls,videoStart,videoLength,progress)}
                }
                val a=audio.await()
                val b=video.await()
                withContext(Dispatchers.Default){
                    early.get().ifEmpty{if(fast)indexedFingerprintMatches(a,b) else fingerprintMatches(a,b)}
                }.also {
                    debugPlayback("music_video_probe_ms="+(SystemClock.elapsedRealtime()-started)+" anchors="+it.size+
                        " fast="+fast+" live_reused="+(live!=null)+" progressive="+early.get().isNotEmpty())
                }
            }
        } finally {provider?.close()}
    }

    private fun videoSources(found:MusicVideoStreams):Pair<MediaSource?,MediaSource?> {
        val http = DefaultHttpDataSource.Factory().setUserAgent(VisionOsPlayer.userAgent)
            .setConnectTimeoutMs(10_000).setReadTimeoutMs(15_000)
        val dash = found.dashManifest()?.let { manifest ->
            DashMediaSource.Factory(DataSource.Factory { ValidatedHttpSource(http.createDataSource(), emptyMap(), false) })
                .createMediaSource(DashManifestParser().parse(Uri.EMPTY, manifest.byteInputStream()))
        }
        val hls = found.hlsUrl?.let { url ->
            HlsMediaSource.Factory(DataSource.Factory { ValidatedHttpSource(http.createDataSource(), emptyMap(), true) })
                .createMediaSource(MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build())
        }
        return dash to hls
    }
    private fun start(found: MusicVideoStreams, speed: Float) {
        val (dash,hls)=videoSources(found)
        val selector = DefaultTrackSelector(app)
        val saver = dataSaverActive(app)
        val quality = MusicVideoQuality.forPlayback(saver)
        // The player's default viewport is derived from the display/window at construction,
        // which can still be portrait during the fullscreen transition. Do not down-rank HD.
        selector.setParameters(selector.buildUponParameters()
            .setViewportSize(Int.MAX_VALUE,Int.MAX_VALUE,true)
            .setMaxVideoSize(quality.maxDimension,quality.maxDimension)
            .setForceHighestSupportedBitrate(quality.preferHighest))
        val bandwidth = DefaultBandwidthMeter.Builder(app)
            .setInitialBitrateEstimate(quality.initialBandwidth).build()
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val exo = ExoPlayer.Builder(app).setTrackSelector(selector).setBandwidthMeter(bandwidth).setAudioAttributes(attributes, true)
            .setHandleAudioBecomingNoisy(true).build()
        exo.addListener(events(exo, hls.takeIf { dash != null },found.videoId,selector,quality))
        exo.playbackParameters = PlaybackParameters(speed)
        exo.setMediaSource(checkNotNull(dash ?: hls))
        streams = found
        val from = listener.onMusicVideoReady(found.durationMs,alignment)
        // The canonical public watch link identifies the exact selected video.
        // Never log the signed DASH/HLS URL or authorization information.
        debugPlayback("music_video_play_request video_id="+found.videoId+
            " watch_url=https://www.youtube.com/watch?v="+found.videoId+
            " stream="+(if(dash!=null)"dash" else "hls")+" position_ms="+from+
            " matched_anchors="+(alignment?.anchors?.size ?: 0)+" quality="+quality.name.lowercase())
        player = exo
        phase = MusicVideoPhase.OPEN
        exo.seekTo(from)
        exo.prepare()
        exo.play()
        listener.onMusicVideoChanged()
    }

    private fun events(exo: ExoPlayer, fallback: MediaSource?,videoId:String,selector:DefaultTrackSelector,
        quality:MusicVideoQuality) = object : Player.Listener {
        private var next = fallback
        private var reportedFrame=false
        private var adaptive = !quality.preferHighest
        private var selectedSummary = ""
        private fun allowAdaptive(reason:String) {
            if(adaptive || player!==exo)return
            adaptive=true
            qualityWatch?.cancel()
            qualityWatch=null
            // Release the preferred-highest selection, not the media source or timeline.
            // The existing DASH or HLS ladder can now react to measured bandwidth.
            selector.setParameters(selector.buildUponParameters().setForceHighestSupportedBitrate(false))
            debugPlayback("music_video_quality_adaptive video_id="+videoId+" reason="+reason)
        }
        override fun onTracksChanged(tracks: Tracks) {
            if(player!==exo)return
            val supported=tracks.groups.filter{it.type==C.TRACK_TYPE_VIDEO}.flatMap{group ->
                (0 until group.length).filter{group.isTrackSupported(it)}.map{group.getTrackFormat(it)}
            }.map{minOf(it.width,it.height)}.filter{it>0}.distinct().sorted().joinToString(",")
            if(supported!=selectedSummary) {
                selectedSummary=supported
                debugPlayback("music_video_supported_resolutions video_id="+videoId+" resolutions="+supported)
            }
        }
        override fun onRenderedFirstFrame() {
            if(player!==exo || reportedFrame)return
            reportedFrame=true
            debugPlayback("music_video_first_frame video_id="+videoId)
        }
        override fun onVideoSizeChanged(size: VideoSize) {
            if (player === exo && size.width > 0 && size.height > 0) {
                aspectRatio = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(.4f, 2.6f)
                videoResolution = "${minOf(size.width,size.height)}p"
                debugPlayback("music_video_resolution video_id="+videoId+" width="+size.width+" height="+size.height+" quality="+videoResolution)
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            if (player !== exo) return
            if(!adaptive) {
                allowAdaptive("playback_error")
                exo.prepare()
                return
            }
            val source = next
            if (source == null) {
                debugPlayback("music_video_failed video_id="+videoId+" error="+error.errorCodeName)
                fail(error, "Could not play the music video.")
                return
            }
            next = null
            reportedFrame=false
            debugPlayback("music_video_stream_fallback video_id="+videoId+" stream=hls error="+error.errorCodeName)
            val at = exo.currentPosition
            exo.setMediaSource(source, at)
            exo.prepare()
        }
        override fun onEvents(player: Player, events: Player.Events) {
            if (this@MusicVideoSession.player !== exo) return
            if(!adaptive && exo.playWhenReady && exo.playbackState==Player.STATE_BUFFERING) {
                if(qualityWatch?.isActive!=true) qualityWatch=scope.launch {
                    delay(quality.bufferingGraceMs)
                    if(player===exo && exo.playWhenReady && exo.playbackState==Player.STATE_BUFFERING)
                        allowAdaptive("slow_buffering")
                }
            } else {
                qualityWatch?.cancel()
                qualityWatch=null
            }
            if (exo.playbackState == Player.STATE_ENDED && events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED))
                listener.onMusicVideoEnded()
            else listener.onMusicVideoChanged()
        }
    }

    private fun fail(error: Exception, message: String) {
        resolvedVideo=null
        ErrorReporter.report("playback", "music_video", error)
        // The listener reads position and play state before it closes this session.
        listener.onMusicVideoFailed(message)
    }

    fun toggle() {
        val exo = player ?: return
        if (exo.playWhenReady && exo.playbackState != Player.STATE_ENDED) exo.pause() else exo.play()
    }
    fun pause() { player?.pause() }
    fun seekTo(positionMs: Long) { player?.seekTo(positionMs) }
    fun setSpeed(speed: Float) { player?.playbackParameters = PlaybackParameters(speed) }

    fun close() {
        job?.cancel()
        job = null
        qualityWatch?.cancel()
        qualityWatch=null
        cancelPreparation()
        val exo = player
        player = null
        streams = null
        alignment=null
        aligning=false
        trackId = null
        phase = MusicVideoPhase.CLOSED
        aspectRatio = 16f / 9f
        videoResolution=null
        exo?.release()
    }
}
