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
import androidx.media3.exoplayer.DefaultLoadControl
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
import `in`.nishantapps.vesper.data.catalog.VideoCandidate
import `in`.nishantapps.vesper.data.catalog.MusicVideoStore
import `in`.nishantapps.vesper.data.catalog.rankMusicVideos
import `in`.nishantapps.vesper.data.catalog.coverLikeVideoIds
import `in`.nishantapps.vesper.ui.localization.appText
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.playback.ValidatedHttpSource
import `in`.nishantapps.vesper.playback.dataSaverActive
import `in`.nishantapps.vesper.playback.meteredConnection
import `in`.nishantapps.vesper.playback.InnerTubeXAudioProvider
import `in`.nishantapps.vesper.playback.RemoteMediaSourceFactory
import `in`.nishantapps.vesper.playback.StreamChoiceTag
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.playback.debugPlayback
import `in`.nishantapps.vesper.playback.PlaybackWorkPriority
import `in`.nishantapps.vesper.playback.PlaybackQualitySelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
        /** Read the current mapped position without pausing the real audio player. */
        fun previewMusicVideoHandoff(durationMs: Long, alignment:AudioVideoAlignment?): VideoPlaybackHandoff
        /** A full-screen texture can render while the original audio is still playing. */
        fun shouldAwaitVideoFrame():Boolean
        /** Video is buffered: silence the song and return the latest playback position. */
        fun onMusicVideoReady(durationMs: Long, alignment:AudioVideoAlignment?): VideoPlaybackHandoff
        fun onMusicVideoChanged()
        fun onMusicVideoEnded()
        fun onMusicVideoFailed(message: String)
    }

    var phase by mutableStateOf(MusicVideoPhase.CLOSED); private set
    var trackId by mutableStateOf<String?>(null); private set
    var aspectRatio by mutableFloatStateOf(16f / 9f); private set
    var videoResolution by mutableStateOf<String?>(null); private set
    var player by mutableStateOf<ExoPlayer?>(null); private set
    var firstFrameRendered by mutableStateOf(false); private set
    private var retiringPlayer by mutableStateOf<ExoPlayer?>(null)
    private var retiringTrackId by mutableStateOf<String?>(null)
    private var retirement:Job?=null
    private var gainRamp:Job?=null
    // The retiring player is paused and used only to keep its existing texture alive.
    val visualPlayer get()=player ?: retiringPlayer
    val visualTrackId get()=trackId ?: retiringTrackId

    val isOpen get() = phase == MusicVideoPhase.OPEN
    val playing get() = player?.isPlaying == true
    val wantsToPlay get() = player?.playWhenReady == true
    val buffering get() = player?.let { it.playWhenReady && it.playbackState == Player.STATE_BUFFERING } == true
    val positionMs get() = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
    val durationMs get() = player?.duration?.takeIf { it > 0 } ?: streams?.durationMs ?: 0L

    private val store by lazy { MusicVideoStore(app) }
    private var job: Job? = null
    private var qualityWatch: Job? = null
    private var qualityUpgrade: Job? = null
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
        val videoReady=CompletableDeferred<Unit>()
        var requestedAt=0L
        var task:Job?=null
        var alignment:AudioVideoAlignment?=null
        var analyzing=false
        var failed=false
    }
    private data class ResolvedVideo(val key:PreparationKey,val streams:MusicVideoStreams,val alignment:AudioVideoAlignment,val at:Long)
    private var resolvedVideo:ResolvedVideo?=null
    private var preparation:Preparation?=null
    private var lastWarmKey:PreparationKey?=null
    private var lastWarmAt=0L
    // One reference decoder and one comparison decoder. Do not compete with
    // the audible player using three simultaneous silent decoders.
    private val fingerprintSlots=Semaphore(2)
    private var captureKey:PreparationKey?=null
    private var referenceFingerprints=linkedMapOf<Pair<Long,Long>,AudioFingerprint>()
    private fun fingerprintsFor(key:PreparationKey): MutableMap<Pair<Long,Long>,AudioFingerprint> {
        if(captureKey!=key){captureKey=key;referenceFingerprints=linkedMapOf()}
        return referenceFingerprints
    }
    private data class LookupKey(val account:String,val track:String,val query:String)
    private data class WarmLookup(val ranked:List<VideoCandidate>?,val streams:MusicVideoStreams?,val verified:ResolvedVideo?=null)
    private data class UpcomingLookup(val key:LookupKey,val at:Long,val task:Deferred<WarmLookup?>)
    private var upcomingLookup:UpcomingLookup?=null
    private var upcomingMetadata:Pair<LookupKey,WarmLookup>?=null
    private var upcomingPreparation:Preparation?=null
    private var upcomingVerified:ResolvedVideo?=null
    private var upcomingBuffer:BufferedUpcoming?=null
    private var upcomingBufferJob:Job?=null
    private var upcomingBufferExpiry:Job?=null
    private var upcomingBufferAttemptAt=0L
    private var upcomingBufferAttempted=false
    private data class VideoDeck(val exo:ExoPlayer,val selector:DefaultTrackSelector,
        val quality:MusicVideoQuality,val bandwidth:DefaultBandwidthMeter,val loadControl:VideoLookaheadLoadControl,
        val primary:MediaSource,var fallback:MediaSource?,var usingDash:Boolean)
    private data class BufferedUpcoming(val verified:ResolvedVideo,val deck:VideoDeck,val at:Long)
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
    fun cancelPrewarm(clearLookup:Boolean=true) {
        if(phase==MusicVideoPhase.CLOSED) {
            cancelPreparation()
            lastWarmKey?.let{LivePlaybackFingerprints.stop(it.liveKey())}
            lastWarmKey=null
            if(clearLookup)cancelUpcoming()
        }
    }
    fun pauseUpcomingLoading() {
        upcomingBufferJob?.cancel()
        upcomingBufferJob=null
        // Stop an unfinished decoder-heavy lookahead on active playback stalls.
        // Completed metadata remains available for a later explicit request.
        if(isOpen && buffering && upcomingPreparation!=null) {
            upcomingLookup?.task?.cancel()
            upcomingPreparation=null
        }
    }
    fun discardUpcomingForOtherTrack(id:String?) {
        if(upcomingLookup?.key?.track!=id)cancelUpcoming()
    }
    private fun releaseUpcomingBuffer() {
        pauseUpcomingLoading()
        upcomingBufferExpiry?.cancel()
        upcomingBufferExpiry=null
        val buffered=upcomingBuffer
        upcomingBuffer=null
        buffered?.deck?.exo?.release()
    }
    fun cancelUpcoming() {
        upcomingLookup?.task?.cancel()
        upcomingLookup=null
        upcomingMetadata=null
        upcomingPreparation=null
        upcomingVerified=null
        releaseUpcomingBuffer()
        upcomingBufferAttemptAt=0L
        upcomingBufferAttempted=false
    }
    private fun freshLookup(lookup:UpcomingLookup,now:Long):Boolean =
        now-lookup.at<90_000L || upcomingBuffer?.let{
            it.verified.key.track==lookup.key.track && it.verified.key.account==lookup.key.account &&
                now-it.at<VIDEO_LOOKAHEAD_TTL_MS
        }==true
    private fun compatibleReference(verified:PreparationKey,requested:PreparationKey):Boolean =
        verified.copy(length=requested.length)==requested && abs(verified.length-requested.length)<=1_500L

    private fun lookupKey(song:MusicVideoQuery)=LookupKey(playbackScope(app),song.trackId,song.searchText)
    private suspend fun searchCandidates(song:MusicVideoQuery):List<VideoCandidate> {
        val started=SystemClock.elapsedRealtime()
        val results=withContext(Dispatchers.IO){client.searchVideos(song.searchText)}
        var ranked=rankMusicVideos(song,results)
        if(ranked.isEmpty()) {
            ranked=rankMusicVideos(song,withContext(Dispatchers.IO){client.searchVideos(song.alternateSearchText)})
        }
        debugPlayback("music_video_search_ms="+(SystemClock.elapsedRealtime()-started)+" candidates="+ranked.size)
        return ranked
    }
    private suspend fun resolveStreams(id:String):MusicVideoStreams? {
        val started=SystemClock.elapsedRealtime()
        return try {withContext(Dispatchers.IO){client.musicVideoStreams(id)}}
        catch(cancel:CancellationException){throw cancel}
        catch(_:Exception){null}
        finally {debugPlayback("music_video_stream_lookup_ms="+(SystemClock.elapsedRealtime()-started))}
    }
    /** Look ahead by one remote song on unmetered networks. Only an independently
     * verified match can enter the bounded in-memory video preload. */
    fun prewarmUpcoming(song:MusicVideoQuery,reference:MediaItem?=null) {
        if(song.durationMs<10_000L || meteredConnection(app) || dataSaverActive(app)) {
            cancelUpcoming();return
        }
        if(preparation?.key?.track==song.trackId)return
        val key=lookupKey(song)
        val now=SystemClock.elapsedRealtime()
        if(upcomingLookup?.let{it.key==key && freshLookup(it,now)}==true)return
        cancelUpcoming()
        val speculative=reference?.let{Preparation(this.key(song,it),now)}
        upcomingPreparation=speculative
        val task=scope.async {
            try {
                val remembered=withContext(Dispatchers.IO){store.videoId(song.trackId)}
                val ranked=searchCandidates(song)
                val streams=(remembered ?: ranked.firstOrNull()?.id)?.let{resolveStreams(it)}
                currentCoroutineContext().ensureActive()
                val warm=WarmLookup(ranked,streams)
                upcomingMetadata=key to warm
                debugPlayback("music_video_lookahead_ready candidates="+ranked.size+" streams="+(streams!=null))
                if(speculative==null || reference==null)return@async warm
                // Reserve the decoder budget until the current video has rendered and
                // its lyric refinement is idle. A pause or stall cancels this work.
                delay(3_000L)
                val stable=withTimeoutOrNull(30_000L) {
                    while(isOpen && (!firstFrameRendered || !playing || buffering || aligning))delay(250L)
                    isOpen && firstFrameRendered && playing && !buffering && !aligning
                } ?: false
                if(!stable || !current(speculative))return@async warm
                val started=SystemClock.elapsedRealtime()
                val verified=try {
                    withTimeoutOrNull(15_000L){
                        findVerified(speculative,song,reference,0L,warmOverride=warm,quickOnly=true)
                    }
                } catch(cancel:CancellationException){throw cancel}
                catch(_:Exception){null}
                debugPlayback("music_video_lookahead_verification_ms="+(SystemClock.elapsedRealtime()-started)+
                    " verified="+(verified!=null))
                if(verified!=null && current(speculative))upcomingVerified=verified
                warm.copy(verified=verified)
            } catch(cancel:CancellationException){throw cancel}
            catch(_:Exception){null}
        }
        upcomingLookup=UpcomingLookup(key,now,task)
    }
    /** Buffer a little of the next verified recording, with no surface or audio focus.
     * Try once promptly for manual skips; refresh only close to the current track's end. */
    fun maybeBufferUpcoming(remainingMs:Long) {
        if(meteredConnection(app) || dataSaverActive(app)){cancelUpcoming();return}
        val warm=upcomingLookup ?: return
        val verified=upcomingVerified?.takeIf{it.key.track==warm.key.track && it.key.account==warm.key.account} ?: return
        val now=SystemClock.elapsedRealtime()
        upcomingBuffer?.let{buffered->
            if(now-buffered.at<VIDEO_LOOKAHEAD_TTL_MS && buffered.deck.exo.playerError==null)return
            releaseUpcomingBuffer()
        }
        if(!isOpen || !playing || buffering || aligning || upcomingBufferJob?.isActive==true)return
        if(!shouldBufferNextVideo(remainingMs,upcomingBufferAttempted,now-upcomingBufferAttemptAt))return
        upcomingBufferAttempted=true
        upcomingBufferAttemptAt=now
        upcomingBufferJob=scope.launch {
            var deck:VideoDeck?=null
            var saved=false
            try {
                if(upcomingLookup!==warm || !isOpen || !playing || buffering)return@launch
                val started=SystemClock.elapsedRealtime()
                val at=verified.alignment.audioToVideo(0L).coerceIn(0L,(verified.streams.durationMs-1L).coerceAtLeast(0L))
                val prepared=createVideoDeck(verified.streams,lookahead=true)
                deck=prepared
                val exo=prepared.exo
                debugPlayback("music_video_next_buffer_start video_id="+verified.streams.videoId+" position_ms="+at)
                prepareVideoDeck(prepared,at,{at},initialTimeoutMs=6_000L,fallbackTimeoutMs=4_000L)
                val goal=minOf(VIDEO_LOOKAHEAD_BUFFER_MS,(verified.streams.durationMs-at).coerceAtLeast(0L))
                // READY alone can mean just 500ms; wait for a small useful opening buffer.
                val ready=withTimeoutOrNull(7_000L) {
                    while(true) {
                        if(upcomingLookup!==warm || !isOpen || !playing || buffering ||
                            meteredConnection(app) || dataSaverActive(app))return@withTimeoutOrNull false
                        exo.playerError?.let{throw it}
                        if(exo.totalBufferedDuration>=goal || exo.bufferedPosition>=verified.streams.durationMs-150L)
                            return@withTimeoutOrNull true
                        delay(100L)
                    }
                    @Suppress("UNREACHABLE_CODE")
                    false
                } ?: false
                if(!ready || upcomingLookup!==warm || playbackScope(app)!=verified.key.account)return@launch
                val buffered=BufferedUpcoming(verified,prepared,SystemClock.elapsedRealtime())
                upcomingBuffer=buffered
                saved=true
                upcomingBufferExpiry?.cancel()
                upcomingBufferExpiry=scope.launch {
                    delay(VIDEO_LOOKAHEAD_TTL_MS)
                    if(upcomingBuffer===buffered) {
                        upcomingBuffer=null
                        upcomingBufferExpiry=null
                        buffered.deck.exo.release()
                        debugPlayback("music_video_next_buffer_expired video_id="+verified.streams.videoId)
                    }
                }
                debugPlayback("music_video_next_buffer_ready_ms="+(SystemClock.elapsedRealtime()-started)+
                    " video_id="+verified.streams.videoId+" buffered_ms="+exo.totalBufferedDuration)
            } catch(cancel:CancellationException){throw cancel}
            catch(_:Exception){debugPlayback("music_video_next_buffer_failed video_id="+verified.streams.videoId)}
            finally {if(!saved)deck?.exo?.release()}
        }
    }
    private suspend fun takeWarmLookup(song:MusicVideoQuery):WarmLookup? {
        val warm=upcomingLookup?.takeIf{it.key==lookupKey(song) && freshLookup(it,SystemClock.elapsedRealtime())}
        if(warm==null) {
            cancelUpcoming()
            return null
        }
        upcomingLookup=null
        // A foreground request takes any completed metadata immediately, without
        // waiting behind a speculative fingerprint probe for the same song.
        upcomingBufferJob?.cancel()
        upcomingBufferJob=null
        try {
            val metadata=upcomingMetadata?.takeIf{it.first==warm.key}?.second
            val cached=metadata?.copy(verified=upcomingVerified ?: metadata.verified)
            return (cached ?: if(!warm.task.isCancelled)withTimeoutOrNull(1_500L){warm.task.await()} else null).also{
                if(it!=null)debugPlayback("music_video_lookahead_hit verified="+(it.verified!=null))
            }
        } finally {
            warm.task.cancel()
            upcomingMetadata=null
            upcomingVerified=null
            if(upcomingPreparation?.key?.track==song.trackId)upcomingPreparation=null
        }
    }
    private fun takeBufferedUpcoming(p:Preparation,found:MusicVideoStreams,positionMs:Long):VideoDeck? {
        val buffered=upcomingBuffer ?: return null
        upcomingBuffer=null
        upcomingBufferExpiry?.cancel()
        upcomingBufferExpiry=null
        val exo=buffered.deck.exo
        val usable=compatibleReference(buffered.verified.key,p.key) &&
            buffered.verified.streams===found && !meteredConnection(app) && !dataSaverActive(app) &&
            exo.playerError==null && canPromoteNextVideo(SystemClock.elapsedRealtime()-buffered.at,
                exo.playbackState==Player.STATE_READY,positionMs,exo.currentPosition,exo.bufferedPosition)
        if(!usable) {
            exo.release()
            debugPlayback("music_video_next_buffer_discard video_id="+buffered.verified.streams.videoId)
            return null
        }
        buffered.deck.loadControl.promote()
        debugPlayback("music_video_next_buffer_hit video_id="+found.videoId+" buffered_ms="+exo.totalBufferedDuration)
        return buffered.deck
    }
    fun discardPrewarmForOtherTrack(id:String?) {
        if(phase!=MusicVideoPhase.CLOSED)return
        if(preparation?.key?.track!=id)cancelPreparation()
        if(lastWarmKey?.track!=id) {
            lastWarmKey?.let{LivePlaybackFingerprints.stop(it.liveKey())}
            lastWarmKey=null
        }
        if(upcomingLookup!=null && upcomingLookup?.key?.track!=id)cancelUpcoming()
        if(resolvedVideo?.key?.track!=id)resolvedVideo=null
    }
    // Speculation is foreground-only and unmetered. The explicit video button
    // can promote this same in-flight work without starting another download.
    fun prewarm(song:MusicVideoQuery,reference:MediaItem?) {
        if(phase!=MusicVideoPhase.CLOSED || reference==null || song.durationMs<8_000L)return
        if(meteredConnection(app) || dataSaverActive(app)) {cancelPrewarm();return}
        val key=key(song,reference)
        if(preparation?.key==key)return
        val now=SystemClock.elapsedRealtime()
        if(lastWarmKey==key && now-lastWarmAt<90_000L)return
        lastWarmKey=key
        lastWarmAt=now
        // While audio-only, warm metadata/stream descriptors only. Never start
        // independent decoders automatically on every track.
        prewarmUpcoming(song)
    }
    private fun current(p:Preparation)=playbackScope(app)==p.key.account &&
        (preparation===p || (upcomingPreparation===p && !meteredConnection(app) && !dataSaverActive(app)))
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
        resolvedVideo?.takeIf { it.key==p.key }?.let { resolvedVideo=it.copy(alignment=value) }
        debugPlayback("music_video_fingerprint_aligned anchors="+value.anchors.size)
        publish(p)
        // Publish immediately; persistence must not hold the UI or first-match gate.
        p.firstMatch.complete(Unit)
        withContext(Dispatchers.IO){alignmentCache.remember(cacheKey,value)}
    }

    fun open(song: MusicVideoQuery, speed: Float, reference:MediaItem?,audioPositionMs:Long=0L) {
        if(phase!=MusicVideoPhase.CLOSED)close()
        releaseRetiring()
        firstFrameRendered=false
        trackId=song.trackId
        phase=MusicVideoPhase.LOADING
        PlaybackWorkPriority.video(true)
        val request=key(song,reference)
        val p=preparation?.takeIf{
            it.key==request && !it.failed && SystemClock.elapsedRealtime()-it.createdAt<120_000L
        } ?: prepare(song,reference,request,warm=false,audioPositionMs=audioPositionMs)
        p.requestedAt=SystemClock.elapsedRealtime()
        p.promoted.complete(Unit)
        job=scope.launch {
            try {
                val found=withTimeoutOrNull(35_000L){p.streams.await()} ?: throw unverifiedVideo()
                if(!current(p) || trackId!=song.trackId)return@launch
                // Streams are published only after independent audio landmarks agree.
                currentCoroutineContext().ensureActive()
                if(!current(p) || trackId!=song.trackId)return@launch
                alignment=p.alignment
                aligning=p.analyzing
                start(p,found,speed)
            } catch(cancel:CancellationException){
                debugPlayback("music_video_open_cancelled phase="+phase)
                throw cancel
            } catch(error:Exception){
                fail(error,(error as? MusicVideoUnavailable)?.message ?: appText(R.string.ui_music_video_load_failed))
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
                    p.streams.completeExceptionally(MusicVideoUnavailable(appText(R.string.ui_video_preparation_canceled)))
                    return@launch
                }
                // A quality handoff already audible must complete before starting
                // independent probes. The service cancels an uncommitted automatic upgrade.
                if(PlaybackQualitySelection.busy.value) {
                    val ready=withTimeoutOrNull(10_000L){PlaybackQualitySelection.busy.first{!it}}
                    if(ready==null)throw MusicVideoUnavailable(appText(R.string.ui_music_video_load_failed))
                }
                // Never silence the current song or publish streams before verifying the recording.
                p.analyzing=true
                publish(p)
                val verified=resolvedVideo?.takeIf{it.key==key && SystemClock.elapsedRealtime()-it.at<120_000L}
                    ?: findVerified(p,song,reference,audioPositionMs)
                currentCoroutineContext().ensureActive()
                if(!current(p))return@launch
                val found=verified.streams
                resolvedVideo=verified
                p.alignment=verified.alignment
                val cacheKey=verifiedCacheKey(key,found)
                val canAnalyze=reference!=null && song.durationMs>=8_000L && found.durationMs>=8_000L && analyzingAllowed(p)
                p.analyzing=canAnalyze
                debugPlayback("music_video_resolved video_id="+found.videoId+
                    " background="+(warm && !p.promoted.isCompleted)+" duration_ms="+found.durationMs+
                    " verified_anchors="+verified.alignment.anchors.size+
                    " available_resolutions="+found.formats.filter{it.isVideo}.map{minOf(it.width,it.height)}.filter{it>0}.distinct().sorted().joinToString(","))
                p.firstMatch.complete(Unit)
                p.streams.complete(found)
                publish(p)
                if(!canAnalyze){LivePlaybackFingerprints.stop(key.liveKey());return@launch}
                val source=checkNotNull(reference)
                LivePlaybackFingerprints.stop(key.liveKey())
                // The two bounded verification windows are complete. Further refinement
                // waits for a real video request; do not keep decoding speculatively.
                p.analyzing=false
                p.promoted.await()
                // Do not let expensive lyric refinements compete with first-frame buffering.
                p.videoReady.await()
                delay(1_500L)
                if(!analyzingAllowed(p))return@launch
                p.analyzing=true
                publish(p)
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
                if(!p.streams.isCompleted)p.streams.completeExceptionally(MusicVideoUnavailable(appText(R.string.ui_video_preparation_canceled)))
                p.analyzing=false
                p.firstMatch.complete(Unit)
                if(current(p))LivePlaybackFingerprints.stop(key.liveKey())
                publish(p)
            }
        }
        return p
    }

    private fun verifiedCacheKey(key:PreparationKey,found:MusicVideoStreams)=fingerprintCacheKey(
        "verified-video-v1",key.account,key.track,key.audioUri.orEmpty(),key.choice.orEmpty(),
        key.length.toString(),found.videoId,found.durationMs.toString())

    private fun unverifiedVideo()=MusicVideoUnavailable(appText(R.string.ui_music_video_recording_not_verified))

    /** Verify the actual recording, not merely that a result has playable streams.
     * The reference fingerprints are reused across candidate attempts and never persisted. */
    private suspend fun findVerified(p:Preparation,song:MusicVideoQuery,reference:MediaItem?,
        audioPositionMs:Long,warmOverride:WarmLookup?=null,quickOnly:Boolean=false):ResolvedVideo = coroutineScope {
        val captured=if(quickOnly)linkedMapOf<Pair<Long,Long>,AudioFingerprint>() else fingerprintsFor(p.key)
        val started=SystemClock.elapsedRealtime()
        val warmed=warmOverride ?: takeWarmLookup(song)
        warmed?.verified?.let{verified->
            val previous=verified.key
            if(compatibleReference(previous,p.key) &&
                verifiedVideoAlignment(verified.alignment.anchors,song.durationMs,verified.streams.durationMs)!=null) {
                if(!current(p))throw CancellationException()
                if(!quickOnly)withContext(Dispatchers.IO) {
                    alignmentCache.remember(verifiedCacheKey(p.key,verified.streams),verified.alignment)
                    store.remember(song.trackId,verified.streams.videoId)
                }
                debugPlayback("music_video_preverified_hit video_id="+verified.streams.videoId)
                return@coroutineScope verified.copy(key=p.key,at=SystemClock.elapsedRealtime())
            }
        }
        val knownStreams=mutableMapOf<String,MusicVideoStreams>()
        val requestedStreams=mutableMapOf<String,Deferred<MusicVideoStreams?>>()
        warmed?.streams?.let{knownStreams[it.videoId]=it}
        val referenceTasks=mutableMapOf<Pair<Long,Long>,Deferred<AudioFingerprint?>>()
        val landmarks=mutableMapOf<String,MutableList<FingerprintAnchor>>()
        // Freeze the live reference before racing so both candidates request identical windows.
        val raceLive=if(quickOnly)null else LivePlaybackFingerprints.recent(p.key.liveKey())
        val lookupScope=this
        fun sharedReference(at:Long,length:Long):Deferred<AudioFingerprint?> {
            val k=at to length
            val cached=captured[k]?.takeIf{it.frames.size>=FAST_MATCH_FRAMES}
            if(cached!=null)return CompletableDeferred(cached)
            return referenceTasks.getOrPut(k) {
                lookupScope.async {
                    try {
                        withTimeoutOrNull(6_500L){
                            captureReference(checkNotNull(reference),at,length)
                        }?.also{if(captured.size<4 && it.frames.size>=FAST_MATCH_FRAMES)captured[k]=it}
                    } catch(cancel:CancellationException){throw cancel}
                    catch(_:Exception){null}
                }
            }
        }
        fun streamTask(id:String)=requestedStreams.getOrPut(id){lookupScope.async{resolveStreams(id)}}
        suspend fun stream(id:String):MusicVideoStreams? {
            return knownStreams[id] ?: streamTask(id).await()?.also{knownStreams[id]=it}
        }
        suspend fun cachedVideo(found:MusicVideoStreams):ResolvedVideo? {
            val cached=withContext(Dispatchers.IO){alignmentCache.read(verifiedCacheKey(p.key,found))}
            if(cached!=null && verifiedVideoAlignment(cached.anchors,song.durationMs,found.durationMs)!=null) {
                debugPlayback("music_video_verified_cache_hit video_id="+found.videoId+" lookup_ms="+(SystemClock.elapsedRealtime()-started))
                return ResolvedVideo(p.key,found,cached,SystemClock.elapsedRealtime())
            }
            return null
        }
        suspend fun tryVideo(id:String,rank:Int,quick:Boolean):ResolvedVideo? {
            currentCoroutineContext().ensureActive()
            if(!current(p))throw CancellationException()
            debugPlayback("music_video_candidate video_id="+id+" source="+(if(quick)"race" else "search")+" rank="+rank)
            val found=stream(id)
            if(found==null) {
                debugPlayback("music_video_candidate_unavailable video_id="+id)
                return null
            }
            cachedVideo(found)?.let{return it}
            if(reference==null || song.durationMs<10_000L || found.durationMs<10_000L)return null
            if(!quickOnly && !p.promoted.isCompleted && (meteredConnection(app) || dataSaverActive(app)))p.promoted.await()
            if(!current(p))throw CancellationException()
            val evidence=landmarks.getOrPut(id){mutableListOf()}
            val map=if(quick)withTimeoutOrNull(12_000L){
                verifyCandidate(p,song,reference,found,audioPositionMs,captured,false,true,::sharedReference,raceLive,evidence)
            } else verifyCandidate(p,song,reference,found,audioPositionMs,captured,rank<=2,points=evidence)
            if(map==null) {
                debugPlayback("music_video_candidate_rejected video_id="+id+" reason="+
                    (if(quick)"quick_pass_no_match" else "no_independent_audio_match"))
                return null
            }
            if(!current(p))throw CancellationException()
            return ResolvedVideo(p.key,found,map,SystemClock.elapsedRealtime())
        }
        suspend fun choose(winner:ResolvedVideo):ResolvedVideo {
            if(!current(p))throw CancellationException()
            // Only the winning candidate is persisted, never a losing concurrent probe.
            if(!quickOnly)withContext(Dispatchers.IO) {
                alignmentCache.remember(verifiedCacheKey(p.key,winner.streams),winner.alignment)
                store.remember(song.trackId,winner.streams.videoId)
            }
            debugPlayback("music_video_candidate_verified video_id="+winner.streams.videoId+" anchors="+winner.alignment.anchors.size+
                " confidence="+winner.alignment.anchors.minOf{it.confidence}+" lookup_ms="+(SystemClock.elapsedRealtime()-started))
            return winner
        }
        try {
            val kept=withContext(Dispatchers.IO){store.videoId(song.trackId)}
            if(kept!=null)stream(kept)?.let{cachedVideo(it)}?.let{return@coroutineScope it}
            if(reference==null || song.durationMs<10_000L)throw unverifiedVideo()
            var ranked=warmed?.ranked?.let{rankMusicVideos(song,it)} ?: searchCandidates(song)
            if(ranked.isEmpty() && kept==null)throw MusicVideoUnavailable(appText(R.string.ui_no_matching_music_video_found))
            val canOverlap=!meteredConnection(app) && !dataSaverActive(app)
            val shortlist=ranked.take(4)
            if(canOverlap)shortlist.take(2).forEach{if(it.id !in knownStreams)streamTask(it.id)}
            val coverLike=if(canOverlap)coverLikeVideoIds(song,shortlist) else emptySet()
            ranked=rankMusicVideos(song,ranked,coverLike)
            debugPlayback("music_video_ranked candidates="+ranked.size+" possible_static_covers="+coverLike.size)
            val candidates=(listOfNotNull(kept)+ranked.map{it.id}).distinct().take(3)
            // Two candidates may share an already decoded live reference. Without one,
            // serial verification avoids competing reference/video decoders and timeouts.
            if(canOverlap && raceLive!=null && !quickOnly && candidates.isNotEmpty()) {
                val raceStarted=SystemClock.elapsedRealtime()
                val racers=candidates.take(2).mapIndexed{i,id->i+1 to id}
                val winner=firstVerifiedCandidate(racers){(rank,id)->
                    try {tryVideo(id,rank,true)}
                    catch(cancel:CancellationException){throw cancel}
                    catch(_:Exception){null}
                }
                debugPlayback("music_video_candidate_race_ms="+(SystemClock.elapsedRealtime()-raceStarted)+
                    " matched="+(winner!=null)+" candidates="+racers.size)
                if(winner!=null)return@coroutineScope choose(winner)
                // Stop any untouched shared audio loads before the rescue stage.
                referenceTasks.values.forEach{it.cancel()}
            }
            if(quickOnly) {
                val id=candidates.firstOrNull() ?: throw unverifiedVideo()
                tryVideo(id,1,true)?.let{return@coroutineScope choose(it)}
                throw unverifiedVideo()
            }
            // No fast result: preserve the deeper matcher for edits, intros and weak windows.
            for((index,id) in candidates.withIndex()) {
                if(index>0 && !p.promoted.isCompleted)p.promoted.await()
                if(!current(p))throw CancellationException()
                tryVideo(id,index+1,false)?.let{return@coroutineScope choose(it)}
            }
            throw unverifiedVideo()
        } finally {
            referenceTasks.values.forEach{it.cancel()}
            requestedStreams.values.forEach{it.cancel()}
        }
    }

    private suspend fun verifyCandidate(p:Preparation,song:MusicVideoQuery,reference:MediaItem,
        found:MusicVideoStreams,audioPositionMs:Long,captured:MutableMap<Pair<Long,Long>,AudioFingerprint>,
        firstRank:Boolean,quick:Boolean=false,
        sharedReference:((Long,Long)->Deferred<AudioFingerprint?>)?=null,
        raceLive:AudioFingerprint?=null,
        points:MutableList<FingerprintAnchor> = mutableListOf()):AudioVideoAlignment? {
        val duration=song.durationMs
        val delta=abs(found.durationMs-duration)
        suspend fun check(at:Long,length:Long,margin:Long,mapped:Long=at,fast:Boolean=true,
            live:AudioFingerprint?=null,timeout:Long=8_000L):List<FingerprintAnchor> {
            if(!current(p))throw CancellationException()
            val start=((mapped-margin).coerceIn(0L,(found.durationMs-5_000L).coerceAtLeast(0L))/100)*100
            val end=(mapped+length+margin).coerceIn(start,found.durationMs)
            if(length<5_000L || end-start<5_000L)return emptyList()
            val key=at to length
            val reused=live ?: captured[key]?.takeIf{it.frames.size>=FAST_MATCH_FRAMES}
            val shared=if(reused==null)sharedReference?.invoke(at,length) else null
            return probeSafely(if(quick)minOf(timeout,6_500L) else timeout){
                probe(reference,found,at,length,start,end-start,fast,reused,shared) { decoded ->
                    // Keep at most four tiny spectral windows for retries; no extra audio copies.
                    if(captured.size<4 && decoded.frames.size>=FAST_MATCH_FRAMES)captured[key]=decoded
                }
            }
        }
        val live=(if(quick)raceLive else LivePlaybackFingerprints.recent(p.key.liveKey()))?.takeIf{
            duration>=30_000L && it.startMs>=0 && it.startMs+it.frames.size*FINGERPRINT_FRAME_MS<=duration
        }
        val initialLength=6_000L
        val requestedAt=if(duration<30_000L) {
            if(audioPositionMs<duration/2)0L else duration-initialLength
        } else if(quick && live==null && audioPositionMs<10_000L)
            (duration*.20).toLong()-initialLength/2 else audioPositionMs-2_000L
        val firstAt=live?.startMs ?: (requestedAt.coerceIn(0L,(duration-initialLength).coerceAtLeast(0L))/100)*100
        val firstLength=live?.let{it.frames.size*FINGERPRINT_FRAME_MS} ?: minOf(initialLength,duration-firstAt)
        val initialMargin=if(quick)(4_000L+delta).coerceIn(4_000L,16_000L)
            else (4_000L+delta).coerceIn(4_000L,35_000L)
        val nextLength=minOf(6_000L,duration)
        val verificationStarted=SystemClock.elapsedRealtime()
        // Reuse completed landmarks if a fast pass timed out before the second
        // independent match. Sequential windows use fewer decoders and the first
        // verified offset narrows the next comparison.
        if(points.isEmpty())points+=check(firstAt,firstLength,initialMargin,live=live)
        fun verified():AudioVideoAlignment? =
            verifiedVideoAlignment(points,duration,found.durationMs)?.also {
                debugPlayback("music_video_verification_ms="+(SystemClock.elapsedRealtime()-verificationStarted)+
                    " parallel=false anchors="+it.anchors.size)
            }
        verified()?.let{return it}
        if(points.isEmpty()) {
            if(quick)return null
            if(!p.promoted.isCompleted)p.promoted.await()
            if(!firstRank)return null
            val length=minOf(duration,12_000L)
            val at=verificationWindowStart(duration,firstAt+firstLength/2,length)
            points+=check(at,length,(12_000L+delta).coerceAtMost(42_000L),fast=false,timeout=12_000L)
        }
        val first=points.maxByOrNull{it.confidence} ?: return null
        val nextAt=verificationWindowStart(duration,first.audioMs,nextLength)
        val offset=first.videoMs-first.audioMs
        if(!quick && !p.promoted.isCompleted && (meteredConnection(app) || dataSaverActive(app)))p.promoted.await()
        // Only a missed/ambiguous landmark takes the slower offset-guided fallback.
        points+=check(nextAt,nextLength,if(quick)5_000L else (5_000L+delta/2).coerceIn(5_000L,25_000L),
            mapped=(nextAt+offset).coerceAtLeast(0L))
        verified()?.let{return it}
        if(firstRank && p.promoted.isCompleted && duration>=30_000L) {
            val length=minOf(duration,12_000L)
            val at=(duration*.50-length/2).toLong().coerceIn(0L,duration-length)/100*100
            if(abs(at+length/2-first.audioMs)>=12_000L && abs(at-nextAt)>=8_000L)
                points+=check(at,length,(10_000L+delta/2).coerceAtMost(30_000L),
                    mapped=(at+offset).coerceAtLeast(0L),fast=false,timeout=12_000L)
        }
        return verified()
    }

    private suspend fun probeSafely(timeoutMs:Long,block:suspend ()->List<FingerprintAnchor>):List<FingerprintAnchor> =
        try { withTimeoutOrNull(timeoutMs){block()} ?: emptyList<FingerprintAnchor>().also{
            debugPlayback("music_video_probe_timeout_ms="+timeoutMs)
        } }
        catch(cancel:CancellationException){throw cancel}
        catch(_:Exception){debugPlayback("music_video_fingerprint_unavailable");emptyList()}

    private suspend fun captureReference(reference:MediaItem,start:Long,length:Long):AudioFingerprint {
        val provider=InnerTubeXAudioProvider(client)
        try {
            val http=DefaultHttpDataSource.Factory().setUserAgent(client.agent)
                .setConnectTimeoutMs(10_000).setReadTimeoutMs(12_000)
            val factory=RemoteMediaSourceFactory(app,provider,
                DefaultMediaSourceFactory(DefaultDataSource.Factory(app,http)),http)
            return fingerprintSlots.withPermit{captureFingerprint(app,factory.createMediaSource(reference),start,length)}
        } finally {provider.close()}
    }

    private suspend fun probe(reference:MediaItem,found:MusicVideoStreams,audioStart:Long,audioLength:Long,
        videoStart:Long,videoLength:Long,fast:Boolean=false,live:AudioFingerprint?=null,
        shared:Deferred<AudioFingerprint?>?=null,onReference:((AudioFingerprint)->Unit)?=null):List<FingerprintAnchor> {
        run {
            val started=SystemClock.elapsedRealtime()
            val audioReady=AtomicReference(live)
            val early=AtomicReference<List<FingerprintAnchor>>(emptyList())
            return coroutineScope {
                val audio=async {
                    val decoded=live ?: if(shared!=null)shared.await() ?: throw unverifiedVideo()
                        else captureReference(reference,audioStart,audioLength)
                    audioReady.set(decoded)
                    if(live==null)onReference?.invoke(decoded)
                    decoded
                }
                val progress:(suspend (AudioFingerprint)->Boolean)?=if(fast) { partial ->
                    val ready=audioReady.get()
                    val points=if(ready!=null)indexedFingerprintMatches(ready,partial) else emptyList()
                    if(points.isNotEmpty())early.set(points)
                    points.isNotEmpty()
                } else null
                val video=async {
                    val (dash,hls)=videoSources(found)
                    try {fingerprintSlots.withPermit{captureFingerprint(app,checkNotNull(dash ?: hls),videoStart,videoLength,progress)}}
                    catch(cancel:CancellationException){throw cancel}
                    catch(error:Exception){if(dash==null || hls==null)throw error
                        fingerprintSlots.withPermit{captureFingerprint(app,hls,videoStart,videoLength,progress)}}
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
        }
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
    /** Wait for enough media to start while the real song continues untouched. */
    private suspend fun awaitBuffered(exo:ExoPlayer,timeoutMs:Long):Boolean {
        exo.playerError?.let{throw it}
        if(exo.playbackState==Player.STATE_READY)return true
        val ready=CompletableDeferred<Unit>()
        val observer=object:Player.Listener {
            override fun onPlaybackStateChanged(state:Int) {
                if(state==Player.STATE_READY)ready.complete(Unit)
                else if(state==Player.STATE_ENDED)ready.completeExceptionally(MusicVideoUnavailable(appText(R.string.ui_music_video_load_failed)))
            }
            override fun onPlayerError(error:PlaybackException){ready.completeExceptionally(error)}
        }
        exo.addListener(observer)
        return try {withTimeoutOrNull(timeoutMs){ready.await();true} ?: false}
        finally {exo.removeListener(observer)}
    }

    private fun createVideoDeck(found:MusicVideoStreams,lookahead:Boolean):VideoDeck {
        val (dash,hls)=videoSources(found)
        val primary=checkNotNull(dash ?: hls)
        val selector=DefaultTrackSelector(app)
        val quality=MusicVideoQuality.forPlayback(dataSaverActive(app))
        selector.setParameters(selector.buildUponParameters()
            .setViewportSize(Int.MAX_VALUE,Int.MAX_VALUE,true)
            .setMaxVideoSize(quality.startupMaxDimension,quality.startupMaxDimension)
            .setForceHighestSupportedBitrate(false))
        val bandwidth=DefaultBandwidthMeter.Builder(app)
            .setInitialBitrateEstimate(quality.initialBandwidth).build()
        val attributes=AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val loadControl=VideoLookaheadLoadControl(lookahead)
        val exo=ExoPlayer.Builder(app).setTrackSelector(selector).setBandwidthMeter(bandwidth)
            .setLoadControl(loadControl).setAudioAttributes(attributes,false)
            .setHandleAudioBecomingNoisy(false).build()
        exo.playWhenReady=false
        return VideoDeck(exo,selector,quality,bandwidth,loadControl,primary,hls.takeIf{dash!=null},dash!=null)
    }

    private suspend fun prepareVideoDeck(deck:VideoDeck,at:Long,fallbackPosition:()->Long,
        initialTimeoutMs:Long=8_000L,fallbackTimeoutMs:Long=7_000L) {
        val exo=deck.exo
        val started=SystemClock.elapsedRealtime()
        debugPlayback("music_video_deck_prepare stream="+(if(deck.usingDash)"dash" else "hls")+" position_ms="+at)
        exo.setMediaSource(deck.primary,at)
        exo.prepare()
        val prepared=try {awaitBuffered(exo,initialTimeoutMs)}
            catch(cancel:CancellationException){throw cancel}
            catch(error:Exception){
                debugPlayback("music_video_deck_prepare_error type="+(if(error is PlaybackException)error.errorCodeName else error.javaClass.simpleName))
                if(deck.fallback==null)throw error;false
            }
        if(!prepared) {
            debugPlayback("music_video_deck_not_ready elapsed_ms="+(SystemClock.elapsedRealtime()-started)+" state="+exo.playbackState)
            val alternate=deck.fallback ?: throw MusicVideoUnavailable(appText(R.string.ui_music_video_load_failed))
            deck.fallback=null
            deck.usingDash=false
            exo.setMediaSource(alternate,fallbackPosition())
            exo.prepare()
            if(!awaitBuffered(exo,fallbackTimeoutMs))throw MusicVideoUnavailable(appText(R.string.ui_music_video_load_failed))
        }
        debugPlayback("music_video_deck_ready elapsed_ms="+(SystemClock.elapsedRealtime()-started)+" buffered_ms="+exo.totalBufferedDuration)
    }

    private suspend fun start(p:Preparation,found: MusicVideoStreams, speed: Float) {
        val started=SystemClock.elapsedRealtime()
        fun preview()=listener.previewMusicVideoHandoff(found.durationMs,p.alignment)
        val initial=preview()
        val warm=takeBufferedUpcoming(p,found,initial.positionMs)
        val deck=warm ?: createVideoDeck(found,lookahead=false)
        val exo=deck.exo
        val selector=deck.selector
        val quality=deck.quality
        val bandwidth=deck.bandwidth
        var transferred=false
        var published=false
        val firstFrame=CompletableDeferred<Unit>()
        val frameObserver=object:Player.Listener {
            override fun onRenderedFirstFrame() {
                if(player!==exo)return
                firstFrameRendered=true
                if(firstFrame.complete(Unit))debugPlayback("music_video_first_frame video_id="+found.videoId+
                    " first_frame_ms="+(SystemClock.elapsedRealtime()-p.requestedAt))
            }
            override fun onPlaybackStateChanged(state:Int) {
                debugPlayback("music_video_deck_state="+state+" video_id="+found.videoId)
            }
        }
        try {
            // Mount the hidden surface BEFORE prepare() so a decoder requiring a
            // surface can reach READY. The audio UI stays visible and audible.
            streams=found
            alignment=p.alignment
            aligning=p.analyzing
            firstFrameRendered=false
            exo.volume=0f
            exo.addListener(frameObserver)
            player=exo
            published=true
            debugPlayback("music_video_deck_published video_id="+found.videoId)

            // The prefetched player retains both the verified stream and its buffered media.
            // No source reset or second prepare is needed on a valid lookahead hit.
            val at=videoStartupPosition(initial,found.durationMs,speed)
            exo.playbackParameters=PlaybackParameters(speed)
            exo.playWhenReady=false
            if(warm==null)prepareVideoDeck(deck,at,{preview().positionMs})
            else if(abs(exo.currentPosition-initial.positionMs)>750L) {
                exo.seekTo(initial.positionMs)
                if(!awaitBuffered(exo,5_000L))throw MusicVideoUnavailable(appText(R.string.ui_music_video_load_failed))
            }
            currentCoroutineContext().ensureActive()
            if(!current(p) || trackId!=p.key.track || phase!=MusicVideoPhase.LOADING)throw CancellationException()
            alignment=p.alignment
            aligning=p.analyzing
            streams=found
            val size=exo.videoSize
            if(size.width>0 && size.height>0) {
                aspectRatio=(size.width*size.pixelWidthHeightRatio/size.height).coerceIn(.4f,2.6f)
                videoResolution=minOf(size.width,size.height).toString()+"p"
            }
            // The provisional texture is already mounted. Only switch from the
            // temporary observer once the active listener is installed.
            exo.addListener(events(exo,deck.fallback,found.videoId,selector,quality,bandwidth,p.requestedAt,firstFrame))
            exo.removeListener(frameObserver)
            if(listener.shouldAwaitVideoFrame()) {
                val waitStarted=SystemClock.elapsedRealtime()
                var rendered=withTimeoutOrNull(VIDEO_FIRST_FRAME_WAIT_MS){firstFrame.await();true} ?: false
                if(!rendered && player===exo && listener.shouldAwaitVideoFrame() && exo.playerError==null) {
                    // Some decoders require playback to render the first frame. The
                    // provisional player has no audio focus, and its gain stays zero.
                    debugPlayback("music_video_prerender_muted_retry")
                    exo.play()
                    try {
                        rendered=withTimeoutOrNull(VIDEO_FIRST_FRAME_WAIT_MS){firstFrame.await();true} ?: false
                    } finally {
                        if(player===exo)exo.pause()
                    }
                }
                debugPlayback("music_video_prerender_wait_ms="+(SystemClock.elapsedRealtime()-waitStarted)+
                    " rendered="+rendered)
                // Remain in audio rather than switching to a black visible player.
                if(!rendered && listener.shouldAwaitVideoFrame())
                    throw MusicVideoUnavailable(appText(R.string.ui_music_video_load_failed))
            }
            exo.playerError?.let{throw it}
            // The source clock has advanced while the texture prepared. Catch up without
            // pausing audio; a fresh seek is avoided when the buffered position is close enough.
            val latest=preview()
            if(abs(latest.positionMs-exo.currentPosition)>250L) {
                exo.seekTo(latest.positionMs)
                if(!awaitBuffered(exo,5_000L))throw MusicVideoUnavailable(appText(R.string.ui_music_video_load_failed))
            }
            currentCoroutineContext().ensureActive()
            if(!current(p) || trackId!=p.key.track || phase!=MusicVideoPhase.LOADING || player!==exo)throw CancellationException()
            val handoff=listener.onMusicVideoReady(found.durationMs,alignment)
            val from=handoff.positionMs
            phase=MusicVideoPhase.OPEN
            transferred=true
            if(abs(exo.currentPosition-from)>150L)exo.seekTo(from)
            // Only one audible player owns audio focus. A brief incoming gain ramp
            // avoids an abrupt attack without mixing differently edited recordings.
            exo.volume=if(handoff.playWhenReady)0f else 1f
            exo.setAudioAttributes(exo.audioAttributes,true)
            exo.setHandleAudioBecomingNoisy(true)
            exo.playWhenReady=handoff.playWhenReady
            if(handoff.playWhenReady)fadeInVideoAudio(exo)
            debugPlayback("music_video_buffer_ready_ms="+(SystemClock.elapsedRealtime()-started)+
                " total_open_ms="+(SystemClock.elapsedRealtime()-p.requestedAt)+
                " video_id="+found.videoId+" watch_url=https://www.youtube.com/watch?v="+found.videoId+
                " stream="+(if(deck.usingDash)"dash" else "hls")+
                " position_ms="+from+" matched_anchors="+(alignment?.anchors?.size ?: 0))
            p.videoReady.complete(Unit)
            listener.onMusicVideoChanged()
        } finally {
            // Cancellation, navigating to another song, and failed preparation all release the
            // provisional player. In those cases the original audio was never paused.
            if(!transferred) {
                if(!published){exo.removeListener(frameObserver);exo.release()}
                else if(player===exo) {
                    exo.removeListener(frameObserver)
                    player=null
                    firstFrameRendered=false
                    exo.release()
                }
                // If close() already removed a published player it also released it.
            }
        }
    }

    private fun events(exo: ExoPlayer, fallback: MediaSource?,videoId:String,selector:DefaultTrackSelector,
        quality:MusicVideoQuality,bandwidth:DefaultBandwidthMeter,requestedAt:Long,
        firstFrame:CompletableDeferred<Unit>) = object : Player.Listener {
        private var next = fallback
        private var reportedFrame=firstFrame.isCompleted
        private var adaptive=true
        private var upgraded=quality.startupMaxDimension==quality.maxDimension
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
            if(player!==exo)return
            firstFrameRendered=true
            firstFrame.complete(Unit)
            if(reportedFrame)return
            reportedFrame=true
            debugPlayback("music_video_first_frame video_id="+videoId+
                " first_frame_ms="+(SystemClock.elapsedRealtime()-requestedAt))
        }
        override fun onVideoSizeChanged(size: VideoSize) {
            if (player === exo && size.width > 0 && size.height > 0) {
                aspectRatio = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(.4f, 2.6f)
                videoResolution = "${minOf(size.width,size.height)}p"
                debugPlayback("music_video_resolution video_id="+videoId+" width="+size.width+" height="+size.height+" quality="+videoResolution)
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            if (player !== exo || phase!=MusicVideoPhase.OPEN) return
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
            if (this@MusicVideoSession.player !== exo || phase!=MusicVideoPhase.OPEN) return
            if(!upgraded && exo.isPlaying && qualityUpgrade?.isActive!=true) {
                qualityUpgrade=scope.launch {
                    delay(1_200L)
                    if(this@MusicVideoSession.player===exo && exo.isPlaying && exo.playbackState==Player.STATE_READY) {
                        upgraded=true
                        val force=quality.forceHighestAfterStartup(bandwidth.bitrateEstimate)
                        adaptive=!force
                        selector.setParameters(selector.buildUponParameters().setMaxVideoSize(quality.maxDimension,quality.maxDimension)
                            .setForceHighestSupportedBitrate(force))
                        debugPlayback("music_video_quality_upgrade video_id="+videoId+
                            " max_dimension="+quality.maxDimension+" force_highest="+force)
                    }
                }
            }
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
        debugPlayback("music_video_open_failed phase="+phase+" type="+
            (if(error is PlaybackException)error.errorCodeName else error.javaClass.simpleName))
        if(upcomingLookup==null)releaseUpcomingBuffer()
        resolvedVideo=null
        ErrorReporter.report("playback", "music_video", error)
        // The listener reads position and play state before it closes this session.
        listener.onMusicVideoFailed(message)
    }

    fun toggle() {
        val exo = player ?: return
        if (exo.playWhenReady && exo.playbackState != Player.STATE_ENDED) exo.pause() else exo.play()
    }
    fun setPlaying(value: Boolean): Boolean {
        val exo = player ?: return false
        if (value) exo.play() else exo.pause()
        return true
    }
    fun pause() { player?.pause() }
    fun seekTo(positionMs: Long) { player?.seekTo(positionMs) }
    fun setSpeed(speed: Float) { player?.playbackParameters = PlaybackParameters(speed) }

    private fun fadeInVideoAudio(exo:ExoPlayer) {
        gainRamp?.cancel()
        gainRamp=scope.launch {
            try {
                withTimeoutOrNull(1_200L){while(player===exo && exo.playWhenReady && !exo.isPlaying)delay(15L)}
                if(player===exo && exo.isPlaying) {
                    repeat(6){step->
                        if(player!==exo || !exo.playWhenReady)return@launch
                        exo.volume=(step+1)/6f
                        delay(15L)
                    }
                }
            } finally {
                if(player===exo)exo.volume=1f
            }
        }
    }

    private fun releaseRetiring() {
        retirement?.cancel()
        retirement=null
        val previous=retiringPlayer
        retiringPlayer=null
        retiringTrackId=null
        previous?.release()
    }

    fun close(animateToAudio:Boolean=false) {
        // A consumed but unpromoted deck must not survive a cancelled mode switch.
        // Preserve the still-queued lookahead when advancing out of the previous video.
        if(upcomingLookup==null)releaseUpcomingBuffer()
        job?.cancel()
        job = null
        gainRamp?.cancel()
        gainRamp=null
        qualityWatch?.cancel()
        qualityWatch=null
        qualityUpgrade?.cancel()
        qualityUpgrade=null
        cancelPreparation()
        releaseRetiring()
        val exo = player
        val oldTrack=trackId
        val retain=animateToAudio && isOpen && firstFrameRendered && exo!=null && oldTrack!=null
        // Move the texture to the retiring slot before clearing the real player, so
        // AndroidView sees the same ExoPlayer throughout the reverse animation.
        if(retain) {
            retiringTrackId=oldTrack
            retiringPlayer=exo
        }
        player = null
        firstFrameRendered=false
        streams = null
        alignment=null
        aligning=false
        trackId = null
        phase = MusicVideoPhase.CLOSED
        PlaybackWorkPriority.video(false)
        if(retain) {
            checkNotNull(exo).pause()
            retirement=scope.launch {
                delay(VIDEO_RETIRE_MS)
                if(retiringPlayer===exo) {
                    retiringPlayer=null
                    retiringTrackId=null
                    exo.release()
                    if(player==null && phase==MusicVideoPhase.CLOSED) {
                        aspectRatio=16f/9f
                        videoResolution=null
                    }
                }
            }
            debugPlayback("music_video_reverse_transition_ms="+VIDEO_REVEAL_MS)
        } else {
            aspectRatio = 16f / 9f
            videoResolution=null
            exo?.release()
        }
    }
}
