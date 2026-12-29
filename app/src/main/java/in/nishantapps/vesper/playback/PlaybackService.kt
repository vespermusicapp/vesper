package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.*
import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.lossless.MonochromeMatchLog
import `in`.nishantapps.vesper.data.lossless.LosslessCatalog
import `in`.nishantapps.vesper.data.lossless.LosslessTag
import kotlinx.coroutines.cancel
import `in`.nishantapps.vesper.playback.history.*
import `in`.nishantapps.vesper.playback.audio.*
import `in`.nishantapps.vesper.playback.video.LiveFingerprintSink
import `in`.nishantapps.vesper.playback.video.LiveFingerprintKey
import `in`.nishantapps.vesper.playback.video.LiveFingerprintBinding
import `in`.nishantapps.vesper.playback.video.LivePlaybackFingerprints
import `in`.nishantapps.vesper.playback.insights.PlaybackInsights
import `in`.nishantapps.vesper.widget.WidgetUpdates
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import `in`.nishantapps.vesper.playback.car.CarLibraryCallback
import `in`.nishantapps.vesper.integration.discord.DiscordPresenceManager
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.sqrt

/** PCM observer: reads decoded playback only; no microphone or recording permission. */
object AudioPulse {
    @Volatile internal var visualsVisible: Boolean = false
    @Volatile var energy: Float = 0f
    @Volatile var bass: Float = 0f
    @Volatile var beat: Float = 0f
}

internal data class PulseFrame(val energy:Float=0f,val bass:Float=0f,val beat:Float=0f)

private fun publishPulse(frame:PulseFrame) {
    AudioPulse.energy=frame.energy
    AudioPulse.bass=frame.bass
    AudioPulse.beat=frame.beat
}

/** Each decoder reports its own PCM observations. Muted/preparing decks cannot drive
 * the shared visuals, and the mixer uses the engine's audible gains during overlap. */
internal class AudiblePulseMixer(private val publish:(PulseFrame)->Unit=::publishPulse) {
    private var primary=PulseFrame()
    private var secondary=PulseFrame()
    private var a=0f
    private var b=0f
    @Synchronized fun sample(incoming:Boolean,frame:PulseFrame) {
        if(incoming)secondary=frame else primary=frame
        emit()
    }
    @Synchronized fun gains(primaryGain:Float,secondaryGain:Float) {
        a=primaryGain.coerceIn(0f,1f);b=secondaryGain.coerceIn(0f,1f)
        emit()
    }
    private fun emit() {
        fun mix(x:Float,y:Float)=sqrt((x*a)*(x*a)+(y*b)*(y*b)).coerceIn(0f,1f)
        publish(PulseFrame(mix(primary.energy,secondary.energy),
            mix(primary.bass,secondary.bass),maxOf(primary.beat*a,secondary.beat*b).coerceIn(0f,1f)))
    }
}

@UnstableApi
internal class PulseProcessor(
    private val analyze:()->Boolean={true},
    private val publish:(PulseFrame)->Unit=::publishPulse
) : BaseAudioProcessor() {
    private var observing=false
    private var low = 0f
    private var baseline = .02f
    private var envelope = 0f
    private var scratch: ByteBuffer = ByteBuffer.allocate(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat
        else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val byteCount = inputBuffer.remaining()
        if (byteCount == 0) return

        // Media3 may hand back the exact ByteBuffer instance returned by getOutput(). Because
        // replaceOutputBuffer() clears and reuses BaseAudioProcessor's internal buffer, writing
        // inputBuffer straight into it throws "The source buffer is this buffer" when both
        // references point to that same buffer. Stage through a private scratch buffer that is
        // never exposed via getOutput() so reading and forwarding are always alias-safe.
        if (scratch.capacity() < byteCount) {
            scratch = ByteBuffer.allocateDirect(byteCount).order(ByteOrder.nativeOrder())
        } else {
            scratch.clear()
        }
        scratch.put(inputBuffer).flip()

        if(!analyze()) {
            if(observing)resetObservation()
            replaceOutputBuffer(byteCount).put(scratch).flip()
            return
        }
        observing=true
        val read = scratch.duplicate().order(ByteOrder.nativeOrder())
        var total = 0.0
        var bassTotal = 0.0
        var n = 0
        while (read.remaining() >= 2) {
            val sample=read.short
            val x = sample / 32768f
            low += .025f * (x - low)
            total += (x * x).toDouble()
            bassTotal += abs(low).toDouble()
            n++
        }
        if (n > 0) {
            val rms = sqrt(total / n).toFloat()
            val b = (bassTotal / n).toFloat()
            baseline = baseline * .96f + b * .04f
            val hit = ((b - baseline * 1.18f) * 30f).coerceIn(0f, 1f)
            envelope = maxOf(hit, envelope * .86f)
            publish(PulseFrame((rms * 3.8f).coerceIn(0f,1f),
                (b * 7f).coerceIn(0f,1f),envelope))
        }
        replaceOutputBuffer(byteCount).put(scratch).flip()
    }

    private fun resetObservation() {
        observing=false
        low = 0f
        baseline = .02f
        envelope = 0f
        publish(PulseFrame())
    }

    override fun onFlush() = resetObservation()

    override fun onReset() {
        onFlush()
        scratch = ByteBuffer.allocate(0)
    }
}

@UnstableApi
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private var carLibrary: CarLibraryCallback? = null
    private var discordPresence: DiscordPresenceManager? = null
    private var debugHaptics: DebugHapticPlayback? = null
    private val catalogLogScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private var catalogLogJob: kotlinx.coroutines.Job? = null
    private var catalogLogItem: Pair<String,Int>? = null
    private var upgradeKey:Pair<String,Int>?=null
    private var upgradeAttempts=0
    private var upgradeRetryAt=0L
    private var upgradeTerminal=false
    private var manualQualityKey:Pair<String,Int>?=null
    private var manualChange:StreamChangeRequest?=null
    private fun resetUpgradeBudget(key:Pair<String,Int>?) {
        if(key==upgradeKey)return
        upgradeKey=key;upgradeAttempts=0;upgradeRetryAt=0L;upgradeTerminal=false
        manualQualityKey=null
        PlaybackQualitySelection.report(null)
    }
    private var debugHapticJob: kotlinx.coroutines.Job? = null
    private var audioProvider: DirectAudioProvider? = null
    private var qualitySources:RemoteMediaSourceFactory?=null
    private lateinit var lastPlayback: LastPlaybackStore
    private lateinit var insights:PlaybackInsights
    private lateinit var audioPrefs:android.content.SharedPreferences
    private var deviceEqMonitor:DeviceEqMonitor?=null
    private var deviceEqObserver:((EqRouteSnapshot)->Unit)?=null
    private lateinit var crossfade:CrossfadeEngine
    private var networkBuffers:BufferNetworkMonitor?=null
    private var networkRecovery:NetworkRecovery?=null
    private var audioListener:android.content.SharedPreferences.OnSharedPreferenceChangeListener?=null
    private val checkpointHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val checkpoint = object : Runnable {
        override fun run() {
            session?.player?.let {
                networkRecovery?.checkpoint()
                publishActiveAudioQuality(it)
                if(it.isPlaying)it.currentMediaItem?.mediaId?.let(::refreshMatchedCurrentTrack)
                if(it.isPlaying) {
                    deviceEqMonitor?.refresh()
                    lastPlayback.save(it)
                }
                insights.sample(it);WidgetUpdates.publish(applicationContext,it);ensureWidgetTick()
            }
            checkpointHandler.postDelayed(this, 5000L)
        }
    }

    // Only a visible lyrics-capable widget needs sub-checkpoint updates.
    // Read the real player position and avoid a launcher transaction unless the rendered line changes.
    private var widgetTickScheduled=false
    private val widgetTick=object:Runnable {
        override fun run() {
            widgetTickScheduled=false
            if(WidgetUpdates.needsLyricTicks()) {
                session?.player?.let { WidgetUpdates.publish(applicationContext,it) }
                ensureWidgetTick()
            }
        }
    }
    private fun ensureWidgetTick() {
        if(!widgetTickScheduled && session!=null && WidgetUpdates.needsLyricTicks()) {
            widgetTickScheduled=true
            checkpointHandler.postDelayed(widgetTick,500L)
        }
    }

    private fun logCatalogPlayback(player: androidx.media3.common.Player) {
        if(networkBuffers?.savingData==true || PlaybackWorkPriority.videoActive.value) {
            catalogLogJob?.cancel();catalogLogJob=null;catalogLogItem=null
            return
        }
        if (!BuildConfig.AUTHORIZED_FLAC_ENABLED) return
        val item = player.currentMediaItem
        MonochromeMatchLog.onPlayback(item?.mediaId,player.currentMediaItemIndex,player.isPlaying)
        val key = item?.let { it.mediaId to player.currentMediaItemIndex }
        if (key != catalogLogItem) {
            catalogLogJob?.cancel()
            catalogLogJob = null
            catalogLogItem = null
        }
        if (!player.isPlaying || item == null || key == null || key == catalogLogItem) return
        catalogLogItem = key
        if (MonochromeMatchLog.hasMatch(item.mediaId)) return
        if (!item.mediaId.startsWith("yt-track-")) {
            if(BuildConfig.DEBUG)android.util.Log.d("VesperMonochrome","catalog_lookup_skipped non_remote_track")
            return
        }
        val title = item.mediaMetadata.title?.toString().orEmpty()
        val artist = item.mediaMetadata.artist?.toString().orEmpty()
        val metadataSeconds = item.mediaMetadata.extras?.getInt("vesper.seconds") ?: 0
        val seconds = player.duration.takeIf { it in 1000L..86_400_000L }?.let { ((it + 500L) / 1000L).toInt() }
            ?: metadataSeconds
        if (title.isBlank() || artist.isBlank()) {
            if(BuildConfig.DEBUG)android.util.Log.d("VesperMonochrome","catalog_lookup_skipped missing_metadata")
            return
        }
        if(BuildConfig.DEBUG)android.util.Log.d("VesperMonochrome","catalog_lookup_started on_playback title=" +
            LosslessCatalog.describe(title) + " artist=" + LosslessCatalog.describe(artist) + " duration=" + seconds)
        catalogLogJob = catalogLogScope.launch {
            try {
                val collected = linkedMapOf<String,LosslessCatalog.Candidate>()
                val queries=LosslessCatalog.lookupQueries(title,artist)
                // Preserve fast single-result lookups; only broaden the playback lookup
                // when none of those results confidently matches the recording.
                for(limit in listOf(1,5)) {
                    if(limit==5)debugPlayback("source_upgrade_catalog_expand")
                    for(query in queries) {
                        if(MonochromeMatchLog.hasMatch(item.mediaId))return@launch
                        val candidates=try { LosslessCatalog.search(query,YouTubeKind.SONG,limit) }
                            catch(e:kotlinx.coroutines.CancellationException){throw e}
                            catch(e:Exception){debugPlayback("source_upgrade_catalog_query_failed limit=$limit");continue}
                        candidates.forEach { collected[it.id]=it }
                        val match=LosslessCatalog.bestMatch(YouTubeKind.SONG,title,artist,seconds,collected.values.toList())
                        if(match!=null) {
                            MonochromeMatchLog.remember(mapOf(item.mediaId to LosslessTag(match.id,YouTubeKind.SONG)))
                            return@launch
                        }
                    }
                }

                if (!MonochromeMatchLog.hasMatch(item.mediaId)) {
                    LosslessCatalog.logRejections(title,artist,seconds,collected.values.toList())
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.w("VesperMonochrome","catalog_lookup_failed " + e.javaClass.simpleName) }
        }
    }

    private fun refreshMatchedCurrentTrack(trackId: String) {
        if(networkBuffers?.savingData==true || PlaybackWorkPriority.videoActive.value)return
        val player=session?.player ?: return
        val active=player.currentMediaItem ?: return
        if(!BuildConfig.AUTHORIZED_FLAC_ENABLED || !player.isPlaying || active.mediaId!=trackId ||
            !trackId.startsWith("yt-track-") || !MonochromeMatchLog.hasMatch(trackId) ||
            active.mediaMetadata.extras?.getString("vesper.scope")!=playbackScope(applicationContext))return
        val sources=qualitySources ?: return
        if(sources.preparedSource(active)?.origin!=PlaybackOrigin.YOUTUBE || !sources.canUpgradeToFlac(trackId))return
        val key=trackId to player.currentMediaItemIndex
        resetUpgradeBudget(key)
        if(manualQualityKey==key || (active.localConfiguration?.tag as? StreamChoiceTag)?.choice?.quality!=null)return
        if(crossfade.sourceUpgradeActive || !SourceUpgradePlanner.canRetry(upgradeAttempts,
                android.os.SystemClock.elapsedRealtime(),upgradeRetryAt,upgradeTerminal))return
        if(!SourceUpgradePlanner.eligible(player.isPlaying,player.duration-player.currentPosition,
                (player as? ExoPlayer)?.skipSilenceEnabled==true))return
        if(!crossfade.canStartSourceUpgrade())return
        // Reserve the attempt before starting: the deck can report a synchronous failure.
        upgradeAttempts++
        debugPlayback("source_upgrade_attempt number=$upgradeAttempts")
        PlaybackQualitySelection.setBusy(true)
        if(!crossfade.upgradeCurrentSource { candidate ->
            observedAudioFormat(candidate,candidate.currentMediaItem?.let(sources::preparedSource))
                ?.let { it.origin==PlaybackOrigin.MONOCHROME && it.codec=="FLAC" }==true
        }) {
            PlaybackQualitySelection.setBusy(false)
            upgradeAttempts--
            upgradeRetryAt=android.os.SystemClock.elapsedRealtime()+SourceUpgradePlanner.RETRY_DELAY_MS
        }
    }

    private fun losslessOptionAvailable(trackId:String):Boolean =
        BuildConfig.AUTHORIZED_FLAC_ENABLED && MonochromeMatchLog.hasMatch(trackId) &&
            qualitySources?.canUpgradeToFlac(trackId)==true

    private fun refreshLosslessOption() {
        val previous=PlaybackQualitySelection.options.value
        val id=previous.trackId ?: return
        PlaybackQualitySelection.publishOptions(previous.copy(losslessAvailable=losslessOptionAvailable(id)))
    }

    private fun changeStream(request:StreamChangeRequest) {
        val player=session?.player ?: return
        val item=player.currentMediaItem ?: return
        val sources=qualitySources ?: return
        val active=ActiveAudioQuality.current.value
        if(item.mediaId!=request.trackId || active?.trackId!=request.trackId || active.origin==PlaybackOrigin.LOCAL ||
            item.mediaMetadata.extras?.getString("vesper.scope")!=playbackScope(applicationContext))return
        val option=request.option
        val key=item.mediaId to player.currentMediaItemIndex
        val available=PlaybackQualitySelection.options.value
        if(option.choice==StreamChoice.LOSSLESS) {
            if(!losslessOptionAvailable(item.mediaId) && !option.matches(active)) {
                PlaybackQualitySelection.report("Lossless is unavailable for this song.");return
            }
        } else if(!option.matches(active) && (available.trackId!=item.mediaId || option !in available.options))return
        if(crossfade.sourceUpgradeActive || PlaybackWorkPriority.videoActive.value) {
            PlaybackQualitySelection.report("Another quality change is in progress.");return
        }
        if(option.matches(active)) {
            manualQualityKey=key
            PlaybackQualitySelection.report(null)
            return
        }
        if(!player.isPlaying) {
            PlaybackQualitySelection.report("Resume playback to switch quality without a restart.");return
        }
        if(!SourceUpgradePlanner.eligible(player.isPlaying,player.duration-player.currentPosition,
                (player as? ExoPlayer)?.skipSilenceEnabled==true)) {
            PlaybackQualitySelection.report("Quality switching needs enough playback time and skip silence turned off.");return
        }
        if(!crossfade.canStartSourceUpgrade()) {
            PlaybackQualitySelection.report("Next song is preparing, or not enough time remains for a smooth switch.")
            return
        }
        manualQualityKey=key
        manualChange=request
        PlaybackQualitySelection.setBusy(true)
        PlaybackQualitySelection.report("Preparing "+option.label+"…")
        val started=crossfade.upgradeCurrentSource(option.choice) { candidate ->
            observedAudioFormat(candidate,candidate.currentMediaItem?.let(sources::preparedSource))?.let(option::matches)==true
        }
        if(!started) {
            manualChange=null
            PlaybackQualitySelection.setBusy(false)
            PlaybackQualitySelection.report("Could not switch right now. Current audio continues.")
        }
    }

    private fun publishActiveAudioQuality(player:androidx.media3.common.Player) {
        val audible=if(::crossfade.isInitialized)crossfade.sourceUpgradeAudiblePlayer ?: player else player
        val source=audible.currentMediaItem?.let { qualitySources?.preparedSource(it) }
        ActiveAudioQuality.publish(observedAudioFormat(audible,source))
    }

    override fun onCreate() {
        super.onCreate()
        audioPrefs=audioPreferences(applicationContext)
        val eqStore=DeviceEqStore(audioPrefs)
        val eqMonitor=DeviceEqMonitor.get(applicationContext)
        deviceEqMonitor=eqMonitor
        eqMonitor.refresh(true)
        // Each AudioSink owns its processors; a shared processor instance would mix two decode threads.
        val toneProcessors=CopyOnWriteArrayList<ToneProcessor>()
        val primaryTones=CopyOnWriteArrayList<ToneProcessor>()
        val pulses=AudiblePulseMixer()
        fun renderers(incoming:Boolean)=object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(PulseProcessor(analyze={AudioPulse.visualsVisible}){pulses.sample(incoming,it)},ToneProcessor(eqStore.effective(eqMonitor.snapshot)).also{tone->toneProcessors.add(tone);if(!incoming)primaryTones.add(tone)}))
                .setEnableFloatOutput(false)
                .setEnableAudioTrackPlaybackParams(false)
                .build().let{sink->if(incoming)sink else LiveFingerprintSink(sink)}
        }
        val youtube = InnerTubeClient(applicationContext)
        val provider = InnerTubeXAudioProvider(youtube)
        audioProvider = provider
        `in`.nishantapps.vesper.playback.cast.StreamCastResolver.bind(provider)
        var updateNativePreload:()->Unit={}
        var wasSavingData=false
        val network=BufferNetworkMonitor(applicationContext){
            updateNativePreload()
            networkRecovery?.networkChanged()
            val saving=networkBuffers?.savingData==true
            if(saving && !wasSavingData) {
                catalogLogJob?.cancel();catalogLogJob=null;catalogLogItem=null
                if(::crossfade.isInitialized)crossfade.deferAutomaticUpgrade()
            }
            wasSavingData=saving
        }
        networkBuffers=network
        network.start()
        val httpFactory = DefaultHttpDataSource.Factory().setUserAgent(youtube.agent)
            .setConnectTimeoutMs(10000).setReadTimeoutMs(15000)
        val http=androidx.media3.datasource.DataSource.Factory{network.observe(httpFactory.createDataSource())}
        val sources = RemoteMediaSourceFactory(
            applicationContext, provider, DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)), http,
            observeNetwork=network::observe
        )
        qualitySources=sources
        val player = ExoPlayer.Builder(this, renderers(false))
            .setMediaSourceFactory(sources.setLoadErrorHandlingPolicy(
                object : DefaultLoadErrorHandlingPolicy() {
                    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                        val causes = generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }.take(16).toList()
                        // Move known remote transport failures to the bounded
                        // service-level recovery path; don't repeatedly load a
                        // stale manifest or wait in a retry loop while offline.
                        if(causes.any{it is RemoteAudioUnavailable || it is AuthorizedFlacFailure ||
                                it is MediaTransientFailure})return C.TIME_UNSET
                        val responseCode=causes.filterIsInstance<MediaHttpFailure>().firstOrNull()?.status
                            ?: causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                        if(responseCode!=null && responseCode>=400)return C.TIME_UNSET
                        if(recoveryFailure(loadErrorInfo.exception)==RecoveryFailure.TRANSIENT)return C.TIME_UNSET
                        return super.getRetryDelayMsFor(loadErrorInfo)
                    }
                }
            ))
            .setBandwidthMeter(network.bandwidthMeter)
            .setLoadControl(NetworkAwareLoadControl({network.snapshot},{network.enabled},sourceInfo=sources::preparedSource,savingData={network.savingData}))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        // Native playlist preloading reuses the next media period, avoiding a second decoder
        // and preserving encoder delay/padding for supported gapless formats.
        var preloadTargetMs=-1
        val preloadPolicy=StablePlaybackTarget<List<Any?>,Int>()
        updateNativePreload=update@{
            if(networkBuffers!==network)return@update
            val next=player.nextMediaItemIndex.takeIf{it in 0 until player.mediaItemCount}
                ?.let(player::getMediaItemAt)
            val now=android.os.SystemClock.elapsedRealtime()
            val media=next?.let{bufferMedia(it,sources.preparedSource(it))}
            val route=network.snapshot
            val preloadBlocked=PlaybackWorkPriority.videoActive.value || PlaybackQualitySelection.busy.value ||
                (media?.remote==true && network.savingData)
            val desired=when {
                next==null || preloadBlocked -> 0
                !network.enabled -> 10_000
                else -> NetworkBufferPolicy.profile(route,checkNotNull(media),
                    player.playbackParameters.speed,now).preloadMs
            }
            val target=preloadPolicy.update(listOf(next?.mediaId,route.generation,network.enabled,preloadBlocked),
                desired,now,immediate=preloadBlocked || next==null || !route.connected || !route.validated)
            if(target!=preloadTargetMs) {
                preloadTargetMs=target
                player.setPreloadConfiguration(if(target==0)ExoPlayer.PreloadConfiguration.DEFAULT
                    else ExoPlayer.PreloadConfiguration(target*1000L))
                debugPlayback("native_preload_target_ms="+target)
            }
        }
        player.addListener(object:androidx.media3.common.Player.Listener {
            override fun onEvents(player:androidx.media3.common.Player,events:androidx.media3.common.Player.Events) {
                updateNativePreload()
            }
        })
        updateNativePreload()
        // The crossfade deck mirrors the primary audio chain but never takes audio focus or noisy routing:
        // it only overlaps the incoming track while the primary player keeps the MediaSession.
        crossfade = CrossfadeEngine(deckFactory = {
            ExoPlayer.Builder(this, renderers(true))
                .setMediaSourceFactory(sources)
                .setBandwidthMeter(network.bandwidthMeter)
                .setLoadControl(NetworkAwareLoadControl({network.snapshot},{network.enabled},secondary=true,sourceInfo=sources::preparedSource,savingData={network.savingData}))
                .setAudioAttributes(AudioAttributes.DEFAULT, false)
                .setHandleAudioBecomingNoisy(false)
                .build()
        },allowSpeculativeDeck={item->
            !PlaybackWorkPriority.videoActive.value &&
                (!network.savingData || !bufferMedia(item,sources.preparedSource(item)).remote)
        },
            onAudibleGains=pulses::gains,analyze=AdaptiveAudioAnalysis(applicationContext)::plan,
            downloadedEdge={from,to->adaptiveCrossfadeReady(applicationContext,from,to)},
            onSourceUpgradeAudio={ bridge ->
                val audible=bridge ?: session?.player
                if(audible!=null)publishActiveAudioQuality(audible)
            },onSourceUpgradeFinished={ id,index,reason ->
                PlaybackQualitySelection.setBusy(false)
                val manual=manualChange
                manualChange=null
                if(manual!=null && manual.trackId==id) {
                    val now=ActiveAudioQuality.current.value
                    PlaybackQualitySelection.report(if(reason=="done" && now?.let(manual.option::matches)==true)
                        null else "Quality switch not completed. Check the active format.")
                }
                if(upgradeKey==(id to index)) {
                    if(reason=="video_priority")upgradeAttempts=(upgradeAttempts-1).coerceAtLeast(0)
                    upgradeRetryAt=android.os.SystemClock.elapsedRealtime()+SourceUpgradePlanner.RETRY_DELAY_MS
                    upgradeTerminal=reason=="done" || SourceUpgradePlanner.terminalFailure(reason)
                    if(!upgradeTerminal && upgradeAttempts<SourceUpgradePlanner.MAX_ATTEMPTS)
                        debugPlayback("source_upgrade_retry_scheduled reason=$reason attempts=$upgradeAttempts")
                }
            })
        fun applyAudioPreferences() {
            val settings=eqStore.effective(eqMonitor.snapshot)
            toneProcessors.forEach { it.preferences=settings }
            player.skipSilenceEnabled=settings.skipSilence
            crossfade.updateCrossfade(settings.crossfadeSeconds,settings.adaptiveCrossfade)
        }
        applyAudioPreferences()
        crossfade.attach(player)
        catalogLogScope.launch {
            PlaybackWorkPriority.videoActive.collect { active ->
                if(active) {
                    crossfade.deferAutomaticUpgradeForVideo()
                    catalogLogJob?.cancel();catalogLogJob=null;catalogLogItem=null
                } else session?.player?.let(::logCatalogPlayback)
                updateNativePreload()
            }
        }
        catalogLogScope.launch {
            PlaybackQualitySelection.busy.collect { updateNativePreload() }
        }
        deviceEqObserver=({ _:EqRouteSnapshot -> applyAudioPreferences() }).also(eqMonitor::observe)
        audioListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_ ->
            checkpointHandler.post { if(session!=null)applyAudioPreferences() }
        }.also(audioPrefs::registerOnSharedPreferenceChangeListener)
        lastPlayback = LastPlaybackStore(applicationContext)
        insights=PlaybackInsights(applicationContext)
        // Restore the queue but do not prepare or autoplay on launch.
        lastPlayback.read()?.let { saved ->
            val items = saved.record.tracks.mapNotNull { playbackItem(applicationContext, saved.record, it) }
            if (items.size == saved.record.tracks.size && saved.index in items.indices) {
                player.setMediaItems(items, saved.index, saved.position)
                player.shuffleModeEnabled = saved.shuffled
                player.repeatMode = saved.repeatMode
            }
        }
        networkRecovery=NetworkRecovery(player,
            connected={network.snapshot.connected && network.snapshot.validated},
            enabled={bufferingPreferences(applicationContext).getBoolean(NETWORK_RECOVERY_KEY,true)},
            validAccount={item,revision->provider.sessionRevision==revision &&
                item.mediaMetadata.extras?.getString("vesper.scope")==playbackScope(applicationContext)},
            revision={provider.sessionRevision},
            retry={replacement,index,position->
                val shouldPlay=player.playWhenReady
                val changed=player.currentMediaItem!=replacement
                sources.invalidate()
                player.stop()
                if(changed) {
                    debugPlayback("quality_recovery_replace_same_position")
                    player.replaceMediaItem(index,replacement)
                }
                player.seekTo(index,position)
                player.prepare()
                player.playWhenReady=shouldPlay
            },
            lowerQuality={item,failure->
                val requested=DataSaverPolicy.read(applicationContext)
                    .quality(resolvedQuality(applicationContext),meteredConnection(applicationContext))
                recoveryStreamChoice(sources.preparedSource(item),requested,
                    item.localConfiguration?.tag as? StreamChoiceTag,
                    requireDifferentFormat=failure==RecoveryFailure.MEDIA_FORMAT)
                    ?.let{item.buildUpon().setTag(it).build()}
            })
        val history=ListeningHistory(applicationContext)
        player.addListener(object : androidx.media3.common.Player.Listener {
            private var recordedItem: androidx.media3.common.MediaItem? = null
            private var recordedIndex = -1
            override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                publishActiveAudioQuality(player)
                val id=player.currentMediaItem?.mediaId
                val itemScope=player.currentMediaItem?.mediaMetadata?.extras?.getString("vesper.scope")
                val active=ActiveAudioQuality.current.value?.takeIf{it.trackId==id}
                val liveChoice=when {
                    active?.origin==PlaybackOrigin.MONOCHROME -> StreamChoice.LOSSLESS
                    active?.selection==com.metrolist.innertubex.extraction.AudioQuality.HIGH -> StreamChoice.LARGE
                    active?.selection==com.metrolist.innertubex.extraction.AudioQuality.MP4 -> StreamChoice.AAC
                    else -> StreamChoice.SMALL
                }
                LivePlaybackFingerprints.bind(if(id!=null && id.startsWith("yt-track-") && itemScope!=null &&
                    player.isPlaying && !crossfade.sourceUpgradeActive) LiveFingerprintBinding(
                        LiveFingerprintKey(itemScope,id,liveChoice.name),player.currentPosition,
                        android.os.SystemClock.elapsedRealtime(),player.playbackParameters.speed) else null)
                resetUpgradeBudget(id?.let { it to player.currentMediaItemIndex })
                if(id!=null && player.isPlaying && MonochromeMatchLog.hasMatch(id) &&
                    manualQualityKey!=(id to player.currentMediaItemIndex) &&
                    (player.currentMediaItem?.localConfiguration?.tag as? StreamChoiceTag)?.choice?.quality==null &&
                    SourceUpgradePlanner.canRetry(upgradeAttempts,android.os.SystemClock.elapsedRealtime(),upgradeRetryAt,upgradeTerminal) &&
                    !crossfade.sourceUpgradeActive && player.currentMediaItem?.let(sources::preparedSource)?.origin==PlaybackOrigin.YOUTUBE) {
                    checkpointHandler.post { refreshMatchedCurrentTrack(id) }
                }
                logCatalogPlayback(player)
                if(player.isPlaying)eqMonitor.refresh()
                insights.sample(player,events.contains(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION))
                if((player.currentMediaItem!=recordedItem &&
                    !(crossfade.sourceUpgradeActive && player.currentMediaItem?.mediaId==recordedItem?.mediaId)) ||
                    player.currentMediaItemIndex!=recordedIndex) {
                    recordedItem=null
                    recordedIndex=-1
                }
                if(player.isPlaying && player.currentMediaItem!=null && recordedItem==null) {
                    history.record(player)
                    recordedItem=player.currentMediaItem
                    recordedIndex=player.currentMediaItemIndex
                } else if(crossfade.sourceUpgradeActive && player.currentMediaItem?.mediaId==recordedItem?.mediaId) {
                    recordedItem=player.currentMediaItem
                }
                if (events.contains(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                    events.contains(androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(androidx.media3.common.Player.EVENT_PLAY_WHEN_READY_CHANGED) ||
                    events.contains(androidx.media3.common.Player.EVENT_TIMELINE_CHANGED) ||
                    events.contains(androidx.media3.common.Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) ||
                    events.contains(androidx.media3.common.Player.EVENT_REPEAT_MODE_CHANGED)) lastPlayback.save(player)
                WidgetUpdates.publish(applicationContext,player)

                ensureWidgetTick()
            }
            private var lastToneTrack:Pair<String,Int>?=null
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                val key=mediaItem?.let{it.mediaId to player.currentMediaItemIndex}
                val sameTrack=key!=null && key==lastToneTrack
                debugPlayback("track_transition reason=$reason same_track=$sameTrack index="+player.currentMediaItemIndex+
                    " upgrade_active="+crossfade.sourceUpgradeActive)
                primaryTones.forEach{it.newTrack()}
                lastToneTrack=key
            }
            override fun onPlaybackStateChanged(state: Int) {
                debugPlayback("state_" + when (state) {
                    androidx.media3.common.Player.STATE_IDLE -> "idle"
                    androidx.media3.common.Player.STATE_BUFFERING -> "buffering"
                    androidx.media3.common.Player.STATE_READY -> "ready"
                    androidx.media3.common.Player.STATE_ENDED -> "ended"
                    else -> "unknown"
                })
            }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int) {
                debugPlayback("play_when_ready_${playWhenReady}_reason_$reason")
            }
            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason:Int) {
                debugPlayback("playback_suppression_$playbackSuppressionReason")
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                debugPlayback("is_playing_" + isPlaying)
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                publishActiveAudioQuality(player)
                val active = player.currentMediaItem
                val flac=active?.let(sources::preparedSource)?.origin==PlaybackOrigin.MONOCHROME
                if(!crossfade.sourceUpgradeActive &&
                    (!flac || recoveryFailure(error) in setOf(RecoveryFailure.TRANSIENT,RecoveryFailure.MEDIA_FORMAT)) &&
                    networkRecovery?.request(error)==true)return
                if (active != null && sources.preparedSource(active)?.origin==PlaybackOrigin.MONOCHROME &&
                    sources.fallbackFromFlac(active.mediaId)) {
                    refreshLosslessOption()
                    val index=player.currentMediaItemIndex
                    val position=player.currentPosition
                    val shouldPlay=player.playWhenReady
                    val revision=provider.sessionRevision
                    debugPlayback("authorized_flac_fallback playback_error_" + error.errorCode)
                    android.os.Handler(player.applicationLooper).post {
                        if(player.currentMediaItem != active || player.currentMediaItemIndex != index || player.playerError !== error ||
                            provider.sessionRevision!=revision || active.mediaMetadata.extras?.getString("vesper.scope")!=playbackScope(applicationContext) ||
                            player.playWhenReady!=shouldPlay) return@post
                        val fallback=active.buildUpon().setTag("vesper-flac-fallback").build()
                        if(crossfade.recoverUpgradePrimary(fallback))return@post
                        player.stop()
                        // Replace the failed source, retaining its stable ID, queue and position.
                        player.replaceMediaItem(index,fallback)
                        player.seekTo(index,position)
                        player.prepare()
                        player.playWhenReady=shouldPlay
                    }
                    return
                }
                debugPlayback("player_error_" + error.errorCode)
                ErrorReporter.report("playback", "player_error", error, error.errorCode)

            }
        })
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val library=CarLibraryCallback(applicationContext)
        carLibrary=library
        session = MediaLibrarySession.Builder(this, player, library).setSessionActivity(activity).build()
        `in`.nishantapps.vesper.playback.cast.GoogleCastPlayback.attach(applicationContext, player)
        catalogLogScope.launch {
            MonochromeMatchLog.newMatches.collect { id ->
                refreshLosslessOption()
                refreshMatchedCurrentTrack(id)
            }
        }
        catalogLogScope.launch {
            PlaybackQualitySelection.requestedTrack.collectLatest { id ->
                if(id==null) {
                    PlaybackQualitySelection.publishOptions(StreamOptionsState())
                    return@collectLatest
                }
                val item=session?.player?.currentMediaItem
                if(item?.mediaId!=id || item.mediaMetadata.extras?.getString("vesper.scope")!=playbackScope(applicationContext)) {
                    PlaybackQualitySelection.publishOptions(StreamOptionsState())
                    return@collectLatest
                }
                PlaybackQualitySelection.publishOptions(StreamOptionsState(id,loading=true,losslessAvailable=losslessOptionAvailable(id)))
                val options=sources.streamOptions(id)
                if(session?.player?.currentMediaItem?.mediaId==id && PlaybackQualitySelection.requestedTrack.value==id)
                    PlaybackQualitySelection.publishOptions(StreamOptionsState(id,options,false,losslessOptionAvailable(id)))
            }
        }
        catalogLogScope.launch {
            PlaybackQualitySelection.request.collect { request ->
                if(request!=null) {
                    PlaybackQualitySelection.consume(request)
                    changeStream(request)
                }
            }
        }
        if (BuildConfig.DEBUG) {
            debugHaptics = DebugHapticPlayback(this, player)
            debugHapticJob = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
                DebugHapticTracks.track.collect { debugHaptics?.refresh() }
            }
        }
        if(BuildConfig.DISCORD_PRESENCE_AVAILABLE) discordPresence=DiscordPresenceManager(applicationContext,player)
        WidgetUpdates.publish(applicationContext,player)
        checkpointHandler.postDelayed(checkpoint, 5000L)
        ensureWidgetTick()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onDestroy() {
        `in`.nishantapps.vesper.playback.cast.GoogleCastPlayback.detach()
        checkpointHandler.removeCallbacks(checkpoint)
        checkpointHandler.removeCallbacks(widgetTick)
        networkRecovery?.close()
        networkRecovery=null
        networkBuffers?.close()
        networkBuffers=null
        audioListener?.let(audioPrefs::unregisterOnSharedPreferenceChangeListener)
        audioListener=null
        deviceEqObserver?.let{deviceEqMonitor?.unobserve(it)}
        deviceEqObserver=null;deviceEqMonitor=null
        catalogLogScope.cancel()
        MonochromeMatchLog.onPlayback(null,-1,false)
        debugHapticJob?.cancel()
        debugHaptics?.close()
        debugHaptics=null
        LivePlaybackFingerprints.bind(null)
        LivePlaybackFingerprints.stop()
        crossfade.release()
        carLibrary?.close()
        carLibrary=null
        discordPresence?.close()
        discordPresence=null
        session?.let { insights.sample(it.player);lastPlayback.save(it.player); WidgetUpdates.publish(applicationContext,it.player,stopped=true); it.player.release(); it.release() }
        session = null
        ActiveAudioQuality.publish(null)
        PlaybackQualitySelection.setBusy(false)
        PlaybackQualitySelection.publishOptions(StreamOptionsState())
        PlaybackQualitySelection.report(null)
        qualitySources=null
        WidgetUpdates.detach()
        `in`.nishantapps.vesper.playback.cast.StreamCastResolver.unbind()
        audioProvider?.close()
        audioProvider = null
        super.onDestroy()
    }
}
