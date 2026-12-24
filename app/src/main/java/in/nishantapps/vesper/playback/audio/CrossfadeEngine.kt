package `in`.nishantapps.vesper.playback.audio

import `in`.nishantapps.vesper.playback.debugPlayback
import `in`.nishantapps.vesper.core.diagnostics.ErrorReporter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val MAX_CROSSFADE_SECONDS=12

internal object FadeMath {
    fun fadeOut(progress: Float): Float = cos(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
    fun fadeIn(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI / 2).toFloat()
    fun handoff(progress: Float): Float = progress.coerceIn(0f, 1f)
}

internal enum class DeckPhase { IDLE, ARMING, READY, STARTING, PLAYING, HANDOFF, BLENDING }
internal enum class FadeAction { NONE, ARM, START_FADE }
internal enum class HandoffAction { WAIT, ALIGN, BLEND, SWITCH, FALLBACK }

/** Scheduling is deliberately separate from Android player side effects. */
internal object CrossfadePlanner {
    const val PREPARE_AHEAD_MS = 12_000L
    const val MIN_OVERLAP_MS = 750L
    const val HANDOFF_MS = 120L
    const val HANDOFF_TIMEOUT_MS = 8_000L
    const val ALIGN_TOLERANCE_MS = 30L
    const val HANDOFF_STABLE_MS = 250L
    const val HANDOFF_CORRECTION_MS = 250L

    fun bufferedForOverlap(positionMs:Long,bufferedPositionMs:Long,overlapMs:Long,durationMs:Long):Boolean {
        if(durationMs<=0 || overlapMs<MIN_OVERLAP_MS)return false
        return bufferedPositionMs>=minOf(durationMs,positionMs+overlapMs+500L)
    }

    fun fadeProgress(remainingMs: Long, crossfadeMs: Long): Float =
        if (crossfadeMs <= 0L) 0f else (1f - remainingMs.toFloat() / crossfadeMs).coerceIn(0f, 1f)

    fun crossfading(crossfadeMs: Long, durationMs: Long, hasNext: Boolean, repeatOne: Boolean, live: Boolean): Boolean =
        crossfadeMs > 0L && durationMs >= MIN_OVERLAP_MS * 2 && hasNext && !repeatOne && !live

    /** Leave room at both ends, particularly for unusually short queue items. */
    fun overlap(requestedMs:Long, outgoingMs:Long, incomingMs:Long):Long =
        minOf(requestedMs, outgoingMs / 2, incomingMs / 2).coerceAtLeast(0L)

    fun prepareWindow(crossfadeMs:Long,speed:Float=1f):Long =
        crossfadeMs + (PREPARE_AHEAD_MS * speed.coerceIn(.5f,2f)).toLong()

    fun tick(phase: DeckPhase, remainingMs: Long, crossfadeMs: Long, deckReady: Boolean,
        eligible:Boolean=true, playing:Boolean=true, speed:Float=1f): FadeAction {
        if (!eligible || !playing || crossfadeMs <= 0L || remainingMs < MIN_OVERLAP_MS) return FadeAction.NONE
        return when {
            phase == DeckPhase.IDLE && remainingMs <= prepareWindow(crossfadeMs,speed) -> FadeAction.ARM
            phase == DeckPhase.READY && deckReady && remainingMs <= crossfadeMs -> FadeAction.START_FADE
            else -> FadeAction.NONE
        }
    }

    fun handoff(primaryPlaying:Boolean, deckPlaying:Boolean, driftMs:Long, elapsedMs:Long,
        seekPending:Boolean):HandoffAction {
        if (!deckPlaying) {
            return if(primaryPlaying || elapsedMs>=HANDOFF_TIMEOUT_MS)HandoffAction.FALLBACK else HandoffAction.WAIT
        }
        if (!primaryPlaying || seekPending) {
            return if(elapsedMs >= HANDOFF_TIMEOUT_MS)HandoffAction.FALLBACK else HandoffAction.WAIT
        }
        if (abs(driftMs)<=ALIGN_TOLERANCE_MS) return HandoffAction.BLEND
        if (elapsedMs>=HANDOFF_TIMEOUT_MS) return HandoffAction.SWITCH
        return HandoffAction.ALIGN
    }
}

/** Same-track quality handoff is independent of the user's song crossfade setting. */
internal object SourceUpgradePlanner {
    const val ALIGN_MS=30L
    const val BLEND_MS=100L
    const val PREPARE_TIMEOUT_MS=35_000L
    const val MAX_ALIGN_ATTEMPTS=3
    const val PRIME_AHEAD_MS=6_000L
    const val START_LEAD_MS=100L
    const val STABLE_MS=250L
    const val CORRECTION_INTERVAL_MS=250L
    const val MAX_SPEED_SYNC_MS=8_000L
    const val MIN_BUFFER_MS=1_000L
    const val MAX_ATTEMPTS=3
    const val RETRY_DELAY_MS=5_000L
    const val RETURN_TIMEOUT_MS=12_000L
    const val MIN_REMAINING_MS=4_000L
    fun eligible(playing:Boolean,remaining:Long,skipSilence:Boolean):Boolean =
        playing && remaining>=MIN_REMAINING_MS && !skipSilence
    // Reserve time for next-track buffering and the return handoff.
    fun transitionReserve(crossfadeMs:Long,speed:Float,hasNext:Boolean):Long =
        if(hasNext)maxOf(10_000L,(10_000L*speed.coerceAtLeast(1f)).toLong(),
            if(crossfadeMs>0)CrossfadePlanner.prepareWindow(crossfadeMs,speed)+2_000L else 0L)
        else MIN_REMAINING_MS
    fun preparationBudget(remainingMs:Long,reserveMs:Long,speed:Float):Long {
        val wallTime=(remainingMs-reserveMs).coerceAtLeast(0L)/speed.coerceAtLeast(.25f)
        return (wallTime.toLong()-RETURN_TIMEOUT_MS-2_000L).coerceIn(0L,PREPARE_TIMEOUT_MS)
    }
    fun aligned(a:Long,b:Long)=abs(a-b)<=ALIGN_MS
    fun compatibleDuration(a:Long,b:Long)=a>0 && b>0 && abs(a-b)<=1_500L
    // Buffer a future position while muted; waiting for the audible clock avoids
    // estimating a variable network seek latency.
    fun primePosition(position:Long,duration:Long,speed:Float,leadMs:Long=PRIME_AHEAD_MS):Long =
        (position+(leadMs*speed).toLong()).coerceAtMost((duration-MIN_REMAINING_MS).coerceAtLeast(position))
    fun startPrimed(referencePosition:Long,primedPosition:Long,speed:Float):Boolean =
        referencePosition+(START_LEAD_MS*speed).toLong()>=primedPosition
    // Only the silent decoder is adjusted. Positive drift means it is ahead.
    fun correctionSpeed(base:Float,driftMs:Long):Float {
        if(abs(driftMs)<=ALIGN_MS/2)return base
        val factor=(1f-driftMs/850f).coerceIn(.55f,1.65f)
        return (base*factor).coerceIn(.25f,3f)
    }
    fun buffered(position:Long,bufferedPosition:Long,speed:Float)=
        bufferedPosition-position>=(MIN_BUFFER_MS*speed.coerceAtLeast(1f)).toLong()
    fun canRetry(attempts:Int,now:Long,retryAt:Long,terminal:Boolean)=
        !terminal && attempts<MAX_ATTEMPTS && now>=retryAt
    fun terminalFailure(reason:String)=reason in setOf("duration_mismatch","track_changed","release")
}

internal data class SourceUpgradePlayback(val trackId:String,val positionMs:Long,val durationMs:Long)
internal object SourceUpgradeBridge {
    private val state=MutableStateFlow<SourceUpgradePlayback?>(null)
    val current=state.asStateFlow()
    fun publish(value:SourceUpgradePlayback?) { state.value=value }
}

/**
 * Two-player overlap on an otherwise native Media3 playlist. The primary remains the sole
 * MediaSession / audio-focus owner. A prepared deck never plays while the primary is paused.
 * In an interrupted overlap prefer ordinary playback over an out-of-sync second song.
 * Native transitions with overlap disabled are untouched (actual gaplessness depends on media).
 */
@UnstableApi
internal class CrossfadeEngine(
    private val deckFactory: () -> ExoPlayer,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val onAudibleGains:(Float,Float)->Unit={_,_->},
    private val analyze:suspend (MediaItem,MediaItem,Long,Long)->AdaptiveFadePlan={_,_,_,max->AdaptiveFadePlanner.plan(max,null,null)},
    /** Both edges decode from saved copies, so an adaptive fade is always accurate. */
    private val downloadedEdge:(MediaItem,MediaItem)->Boolean={_,_->false},
    private val onSourceUpgradeAudio:(Player?)->Unit={},
    private val onSourceUpgradeFinished:(String,Int,String)->Unit={_,_,_->},
    private val allowSpeculativeDeck:(MediaItem)->Boolean={true}
) {
    private data class Target(val fromIndex:Int,val from:MediaItem,val toIndex:Int,val to:MediaItem)
    private var primary: ExoPlayer? = null
    private var deck: ExoPlayer? = null
    private val analysisScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var analysisJob:Job?=null
    private var adaptive=false
    private var activeAdaptive=false
    private var adaptivePlan:AdaptiveFadePlan?=null
    private var planApplied=false
    private var blendLinear=0f
    private var requestedMs = 0L
    private var activeMs = 0L
    private var phase = DeckPhase.IDLE
    private var target:Target?=null
    private var blocked:Pair<Int,MediaItem?>?=null
    private var fadeWindowMs=0L
    private var startedAt=0L
    private var handoffElapsed=0L
    private var blendElapsed=0L
    private var handoffNormal:PlaybackParameters?=null
    private var handoffExpected:PlaybackParameters?=null
    private var handoffStableSince:Long?=null
    private var handoffCorrectionAt=0L
    private var seekAt=0L
    private var expectedSeek:Long?=null
    private var seeking=false
    private var lastTick=0L
    private var tickScheduled=false
    private var released=false
    private data class Upgrade(val original:MediaItem,val index:Int,val replacement:MediaItem,
        val normalParameters:PlaybackParameters,
        var committed:Boolean=false,var bridgeAudible:Boolean=false,var outcome:String="cancelled",
        var expectedPrimaryParameters:PlaybackParameters?=null)
    private var upgrade:Upgrade?=null
    private var upgradeJob:Job?=null
    private var upgradeMutation=false
    val sourceUpgradeAudiblePlayer:Player? get()=deck?.takeIf { upgrade?.bridgeAudible==true && it.isPlaying }
    val sourceUpgradeActive:Boolean get()=upgrade!=null
    private var upgradeExpectedSeek:Long?=null
    private var upgradeSeekAt=0L

    private var primaryGain=1f
    private var deckGain=0f
    private val handler = Handler(Looper.getMainLooper())

    fun attach(player: ExoPlayer) {
        primary=player
        lastTick=clock()
        player.addListener(listener)
        handler.removeCallbacks(tick)
        tickScheduled=false
        updateTick()
    }

    /** Freeze an audible overlap's duration; changes apply to the next transition. */
    fun updateCrossfade(seconds: Int, adaptiveMode:Boolean=false) {
        val next=seconds.coerceIn(0,MAX_CROSSFADE_SECONDS)*1000L
        if(next==requestedMs && adaptive==adaptiveMode)return
        requestedMs=next;adaptive=adaptiveMode
        if(upgrade==null && (phase==DeckPhase.ARMING || phase==DeckPhase.READY))cancelFade("setting_changed",false)
        blocked=null
        updateTick()
    }

    fun release() {
        released=true
        abortUpgrade("release")
        analysisScope.cancel()
        handler.removeCallbacks(tick)
        tickScheduled=false
        primary?.removeListener(listener)
        cancelFade("release",false)
        deck?.let { it.removeListener(deckListener);it.release() }
        deck=null;primary=null
        onAudibleGains(0f,0f)
    }

    private fun updateTick() {
        val player=primary
        val needed=!released && player!=null && upgrade==null &&
            (phase!=DeckPhase.IDLE || (requestedMs>0L && player.isPlaying))
        if(!needed) {
            if(tickScheduled)handler.removeCallbacks(tick)
            tickScheduled=false
            lastTick=0L
        } else if(!tickScheduled) {
            if(lastTick==0L)lastTick=clock()
            tickScheduled=true
            handler.postDelayed(tick,if(phase==DeckPhase.IDLE)200L else 20L)
        }
    }

    private val tick=object:Runnable {
        override fun run() {
            tickScheduled=false
            if(released)return
            val now=clock()
            val elapsed=(now-lastTick).coerceIn(0L,250L)
            lastTick=now
            try { step(now,elapsed) }
            catch(e:Exception) {
                ErrorReporter.report("playback","crossfade",e)
                cancelFade("exception")
            }
            updateTick()
        }
    }

    private fun intended(player:Player)=player.playWhenReady &&
        player.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
        player.playbackState!=Player.STATE_IDLE && player.playbackState!=Player.STATE_ENDED

    private fun gains(out:Float,incoming:Float) {
        val a=out.coerceIn(0f,1f);val b=incoming.coerceIn(0f,1f)
        if(primaryGain!=a){primaryGain=a;primary?.volume=a}
        if(deckGain!=b){deckGain=b;deck?.volume=b}
        publishGains()
    }

    private fun publishGains()=onAudibleGains(
        if(primary?.isPlaying==true)primaryGain else 0f,
        if(deck?.isPlaying==true)deckGain else 0f)

    private fun nextTarget(player:Player):Target? {
        val from=player.currentMediaItem ?: return null
        val next=player.nextMediaItemIndex
        if(next==C.INDEX_UNSET || next==player.currentMediaItemIndex || next !in 0 until player.mediaItemCount)return null
        return Target(player.currentMediaItemIndex,from,next,player.getMediaItemAt(next))
    }

    private fun isHandoff()=phase==DeckPhase.HANDOFF || phase==DeckPhase.BLENDING

    private fun step(now:Long,elapsed:Long) {
        val player=primary ?: return
        val current=deck
        if(upgrade!=null)return
        if(isHandoff()) {
            handoffStep(player,current,elapsed,now)
            return
        }
        val candidate=nextTarget(player)
        val remaining=player.duration-player.currentPosition
        val duration=if(phase==DeckPhase.IDLE)requestedMs else activeMs
        val eligible=CrossfadePlanner.crossfading(duration,player.duration,candidate!=null,
            player.repeatMode==Player.REPEAT_MODE_ONE,player.isCurrentMediaItemLive)
        if(phase!=DeckPhase.IDLE && (!eligible || candidate!=target || current?.playerError!=null || (activeAdaptive && player.skipSilenceEnabled))) {
            cancelFade("target_changed")
            return
        }
        if(!player.isPlaying) {
            if(phase==DeckPhase.ARMING || phase==DeckPhase.READY) {
                if(!intended(player))cancelFade("primary_paused",false)
            } else if(phase!=DeckPhase.IDLE)cancelFade("primary_interrupted")
            publishGains()
            return
        }
        if(candidate!=null && !allowSpeculativeDeck(candidate.to)) {
            // A network change must never tear down an audible overlap/handoff.
            if(phase==DeckPhase.ARMING || phase==DeckPhase.READY)cancelFade("speculative_deck_deferred",false)
            if(phase==DeckPhase.IDLE)return
        }
        if(phase==DeckPhase.IDLE && (blocked==(player.currentMediaItemIndex to player.currentMediaItem)))return
        if(phase==DeckPhase.ARMING && current?.playbackState==Player.STATE_READY) {
            phase=DeckPhase.READY
            debugPlayback("crossfade_deck_ready")
        }
        if(phase==DeckPhase.IDLE) {
            if(adaptive && eligible && (player.skipSilenceEnabled || (candidate!=null &&
                (adaptiveAlbumBoundary(candidate.from,candidate.to,!player.shuffleModeEnabled && candidate.toIndex==candidate.fromIndex+1) ||
                    downloadedEdge(candidate.from,candidate.to))))) {
                return
            }
            if(CrossfadePlanner.tick(phase,remaining,duration,false,eligible,true,
                    player.playbackParameters.speed)==FadeAction.ARM && candidate!=null)arm(player,candidate)
            return
        }
        if(current==null){cancelFade("missing_deck");return}
        if(phase==DeckPhase.ARMING || phase==DeckPhase.READY) {
            if(remaining<CrossfadePlanner.MIN_OVERLAP_MS){cancelFade("not_ready_in_time");return}
            if(phase==DeckPhase.READY) {
                if(activeAdaptive && !planApplied) {
                    val plan=adaptivePlan ?: if(remaining<=AdaptiveFadePlanner.FALLBACK_MS)
                        AdaptiveFadePlanner.plan(activeMs,null,null) else return
                    if(plan.overlapMs<CrossfadePlanner.MIN_OVERLAP_MS){cancelFade("adaptive_native_"+plan.reason);return}
                    activeMs=plan.overlapMs;blendLinear=plan.linearBlend;planApplied=true
                    analysisJob?.cancel();analysisJob=null
                    debugPlayback("adaptive_crossfade_"+plan.reason+"_"+activeMs)
                }
                val window=CrossfadePlanner.overlap(activeMs,player.duration,current.duration)
                if(current.isCurrentMediaItemLive || window<CrossfadePlanner.MIN_OVERLAP_MS) {
                    cancelFade("incoming_ineligible");return
                }
                val ready=current.playbackState==Player.STATE_READY &&
                    CrossfadePlanner.bufferedForOverlap(current.currentPosition,current.bufferedPosition,
                        minOf(window,remaining),current.duration)
                if(CrossfadePlanner.tick(phase,remaining,window,ready,
                        eligible,true)==FadeAction.START_FADE)startFade(player,current,now)
            }
            return
        }
        if(phase==DeckPhase.STARTING) {
            if(current.isPlaying && remaining>=CrossfadePlanner.MIN_OVERLAP_MS) {
                // Start at full outgoing gain, even if the decoder became ready late.
                fadeWindowMs=minOf(remaining,CrossfadePlanner.overlap(activeMs,player.duration,current.duration))
                phase=DeckPhase.PLAYING
                debugPlayback("crossfade_fade_started")
            } else if(remaining<CrossfadePlanner.MIN_OVERLAP_MS || now-startedAt>1_000L) {
                cancelFade("deck_start_timeout");return
            }
        }
        if(phase==DeckPhase.PLAYING) {
            if(!current.isPlaying || current.playbackParameters!=player.playbackParameters ||
                current.skipSilenceEnabled!=player.skipSilenceEnabled) {
                cancelFade("deck_interrupted");return
            }
            val progress=CrossfadePlanner.fadeProgress(remaining,fadeWindowMs)
            val (out,incoming)=adaptiveFadeGains(progress,blendLinear)
            gains(out,incoming)
        }
    }

    /**
     * Keep the original decoder audible while the same track is prepared on the spare deck.
     * Once the new deck is verified and aligned, it covers the MediaSession player's reload.
     */
    fun deferAutomaticUpgrade() {
        val u=upgrade ?: return
        if(!u.committed && !u.bridgeAudible && deckGain==0f &&
            u.replacement.localConfiguration?.tag !is `in`.nishantapps.vesper.playback.StreamChoiceTag)
            abortUpgrade("data_saver")
    }

    // Cancel only an automatic, still-inaudible preparation. Once its deck is
    // audible, finish the handoff; a foreground video waits for busy=false.
    fun deferAutomaticUpgradeForVideo() {
        val u=upgrade ?: return
        if(!u.committed && !u.bridgeAudible && deckGain==0f &&
            u.replacement.localConfiguration?.tag !is `in`.nishantapps.vesper.playback.StreamChoiceTag)
            abortUpgrade("video_priority")
    }

    private fun upgradeBudget(player:ExoPlayer):Long {
        val reserve=SourceUpgradePlanner.transitionReserve(requestedMs,player.playbackParameters.speed,nextTarget(player)!=null)
        return SourceUpgradePlanner.preparationBudget(player.duration-player.currentPosition,reserve,player.playbackParameters.speed)
    }

    fun canStartSourceUpgrade():Boolean {
        val player=primary ?: return false
        return !released && upgrade==null && phase==DeckPhase.IDLE &&
            SourceUpgradePlanner.eligible(player.isPlaying,player.duration-player.currentPosition,player.skipSilenceEnabled) &&
            upgradeBudget(player)>=8_000L
    }

    fun upgradeCurrentSource(choice:`in`.nishantapps.vesper.playback.StreamChoice?=null,isVerified:(Player)->Boolean):Boolean {
        val player=primary ?: return false
        val item=player.currentMediaItem ?: return false
        if(!canStartSourceUpgrade())return false
        val replacement=item.buildUpon().setTag(choice?.let{ `in`.nishantapps.vesper.playback.StreamChoiceTag(it) } ?: Any()).build()
        val u=Upgrade(item,player.currentMediaItemIndex,replacement,player.playbackParameters)
        upgrade=u
        updateTick()
        upgradeJob=analysisScope.launch {
            try { performUpgrade(player,u,isVerified) }
            catch(e:CancellationException){throw e}
            catch(e:Exception){u.outcome="exception";ErrorReporter.report("playback","source_upgrade",e)}
            finally { if(upgrade===u)finishUpgrade(u.outcome) }
        }
        return true
    }

    private fun sameUpgradeTarget(player:Player,u:Upgrade):Boolean =
        upgrade===u && player.currentMediaItemIndex==u.index &&
            player.currentMediaItem?.mediaId==u.original.mediaId &&
            (u.committed || player.currentMediaItem==u.original) &&
            player.currentMediaItem?.mediaMetadata?.extras?.getString("vesper.scope")==
                u.original.mediaMetadata.extras?.getString("vesper.scope") &&
            player.playWhenReady && player.playbackSuppressionReason==Player.PLAYBACK_SUPPRESSION_REASON_NONE

    private fun publishBridge(u:Upgrade,current:ExoPlayer) {
        if(!u.bridgeAudible)return
        SourceUpgradeBridge.publish(if(current.isPlaying)
            SourceUpgradePlayback(u.original.mediaId,current.currentPosition,current.duration) else null)
        onSourceUpgradeAudio(current.takeIf { it.isPlaying })
    }

    private suspend fun performUpgrade(player:ExoPlayer,u:Upgrade,isVerified:(Player)->Boolean) {
        val current=deck ?: deckFactory().also { deck=it;it.addListener(deckListener) }
        current.playWhenReady=false
        current.volume=0f;deckGain=0f
        current.playbackParameters=player.playbackParameters
        current.skipSilenceEnabled=player.skipSilenceEnabled
        // Prime a future timestamp on the muted deck. Never repeatedly seek around
        // the audible position while remote buffering alternates between fast and slow.
        val startAt=SourceUpgradePlanner.primePosition(player.currentPosition,player.duration,u.normalParameters.speed)
        val choice=(u.replacement.localConfiguration?.tag as? `in`.nishantapps.vesper.playback.StreamChoiceTag)?.choice
        current.setMediaItems(listOf(u.replacement.buildUpon().setTag(choice?.let{
            `in`.nishantapps.vesper.playback.StreamChoiceTag(it)
        } ?: Any()).build()),0,startAt)
        current.prepare()
        debugPlayback("source_upgrade_preparing prime_ms=$startAt")
        val prepareDeadline=clock()+upgradeBudget(player)
        fun stillCurrent()=sameUpgradeTarget(player,u) && player.isPlaying && !player.skipSilenceEnabled &&
            upgradeBudget(player)>0L
        fun fail(reason:String) { u.outcome=reason }
        while(current.playbackState!=Player.STATE_READY) {
            if(!stillCurrent()){fail("primary_interrupted");return}
            if(current.playerError!=null){fail("deck_error");return}
            if(clock()>=prepareDeadline){fail("prepare_timeout");return}
            delay(40)
        }
        if(!stillCurrent()){fail("primary_interrupted");return}
        if(!isVerified(current)){fail("not_verified_flac");return}
        if(!SourceUpgradePlanner.compatibleDuration(player.duration,current.duration)) {
            debugPlayback("source_upgrade_duration_mismatch primary_ms="+player.duration+" flac_ms="+current.duration)
            fail("duration_mismatch");return
        }
        debugPlayback("source_upgrade_deck_ready")
        val initialLag=player.currentPosition-current.currentPosition
        val retryLead=(SourceUpgradePlanner.PRIME_AHEAD_MS+
            (initialLag/u.normalParameters.speed.coerceAtLeast(.25f)).toLong().coerceAtLeast(0L)).coerceAtMost(12_000L)
        var aligned=false
        for(attempt in 1..SourceUpgradePlanner.MAX_ALIGN_ATTEMPTS) {
            if(!stillCurrent()){fail("primary_interrupted");return}
            if(clock()>=prepareDeadline){fail("align_timeout");return}
            if(player.duration-player.currentPosition<SourceUpgradePlanner.MIN_REMAINING_MS){fail("near_end");return}
            current.pause()
            current.playbackParameters=u.normalParameters
            if(attempt>1 || player.currentPosition-current.currentPosition>2_500L) {
                val target=SourceUpgradePlanner.primePosition(player.currentPosition,current.duration,u.normalParameters.speed,retryLead)
                current.seekTo(target)
                debugPlayback("source_upgrade_reprime attempt=$attempt target_ms=$target")
            }
            // A paused decoder can prebuffer without chasing the moving Opus clock.
            while(current.playbackState!=Player.STATE_READY ||
                !SourceUpgradePlanner.buffered(current.currentPosition,current.bufferedPosition,u.normalParameters.speed) ||
                !SourceUpgradePlanner.startPrimed(player.currentPosition,current.currentPosition,u.normalParameters.speed)) {
                if(!stillCurrent()){fail("primary_interrupted");return}
                if(current.playerError!=null){fail("deck_error");return}
                if(clock()>=prepareDeadline){fail("prime_timeout");return}
                if(player.duration-player.currentPosition<SourceUpgradePlanner.MIN_REMAINING_MS){fail("near_end");return}
                delay(30)
            }
            debugPlayback("source_upgrade_prime_ready attempt=$attempt drift_ms="+(current.currentPosition-player.currentPosition))
            current.play()
            val alignDeadline=minOf(prepareDeadline,clock()+SourceUpgradePlanner.MAX_SPEED_SYNC_MS)
            aligned=alignMuted(player,current,u,alignDeadline,false) { stillCurrent() }
            debugPlayback("source_upgrade_alignment attempt=$attempt drift_ms="+(current.currentPosition-player.currentPosition)+
                " buffered_ms="+(current.bufferedPosition-current.currentPosition)+" ready=$aligned")
            if(aligned)break
        }
        if(!aligned){fail("alignment_or_buffer");return}
        if(!stillCurrent() || !isVerified(current)){fail("verification_changed");return}
        if(clock()>=prepareDeadline){fail("prepare_timeout");return}
        if(current.duration-current.currentPosition<SourceUpgradePlanner.MIN_REMAINING_MS){fail("near_end");return}
        debugPlayback(if(choice==null || choice==`in`.nishantapps.vesper.playback.StreamChoice.LOSSLESS)
            "source_upgrade_blend_to_flac" else "source_upgrade_blend_to_stream")
        val fadeStart=clock()
        while(true) {
            if(!sameUpgradeTarget(player,u) || !player.isPlaying || !current.isPlaying ||
                !SourceUpgradePlanner.aligned(current.currentPosition,player.currentPosition)) {
                u.outcome="blend_interrupted";return
            }
            val mix=((clock()-fadeStart).toFloat()/SourceUpgradePlanner.BLEND_MS).coerceIn(0f,1f)
            gains(1f-mix,mix)
            if(mix>=1f)break
            delay(20)
        }
        // The FLAC deck is now audible. Do not stop the primary before this point.
        u.bridgeAudible=true
        publishBridge(u,current)
        u.committed=true
        upgradeMutation=true
        try {
            val at=SourceUpgradePlanner.primePosition(current.currentPosition,current.duration,u.normalParameters.speed,4_000L)
            player.replaceMediaItem(u.index,u.replacement)
            seekUpgradePrimary(player,u.index,at)
            if(player.playbackState==Player.STATE_IDLE)player.prepare()
        } finally { upgradeMutation=false }
        debugPlayback("source_upgrade_primary_reload")
        u.outcome="bridge_interrupted"
        // The verified FLAC deck stays at the requested speed and audible. The
        // muted session decoder converges without repeated network range seeks.
        while(sameUpgradeTarget(player,u) && current.isPlaying) {
            publishBridge(u,current)
            val alignedMain=alignMuted(current,player,u,clock()+SourceUpgradePlanner.RETURN_TIMEOUT_MS,true) {
                sameUpgradeTarget(player,u) && current.isPlaying
            }
            if(!sameUpgradeTarget(player,u) || !current.isPlaying)return
            if(alignedMain) {
                val start=clock()
                while(sameUpgradeTarget(player,u) && current.isPlaying && player.isPlaying) {
                    if(!SourceUpgradePlanner.aligned(player.currentPosition,current.currentPosition))break
                    val mix=((clock()-start).toFloat()/SourceUpgradePlanner.BLEND_MS).coerceIn(0f,1f)
                    gains(mix,1f-mix)
                    if(mix>=1f){
                        u.outcome=if(isVerified(player))"done" else "primary_fallback"
                        debugPlayback("source_upgrade_"+u.outcome);return
                    }
                    delay(20)
                }
                gains(0f,1f)
            } else {
                debugPlayback("source_upgrade_primary_sync_wait drift_ms="+(player.currentPosition-current.currentPosition))
            }
            delay(40)
        }
    }

    // Internal speed changes are restricted to a muted decoder; restore the
    // exact user speed/pitch before the volume blend and on every exit.
    private fun setMutedParameters(target:ExoPlayer,u:Upgrade,parameters:PlaybackParameters,isPrimary:Boolean) {
        if(isPrimary)u.expectedPrimaryParameters=parameters
        if(target.playbackParameters==parameters)return
        val previous=upgradeMutation
        if(isPrimary)upgradeMutation=true
        try { target.playbackParameters=parameters } finally { upgradeMutation=previous }
    }

    private fun restorePrimaryParameters(u:Upgrade) {
        val player=primary ?: return
        val expected=u.expectedPrimaryParameters ?: return
        // A real user speed change wins over the temporary correction.
        if(player.playbackParameters==expected)setMutedParameters(player,u,u.normalParameters,true)
    }

    private suspend fun alignMuted(reference:ExoPlayer,muted:ExoPlayer,u:Upgrade,deadline:Long,
        isPrimary:Boolean,valid:()->Boolean):Boolean {
        var stableSince:Long?=null
        var lastCorrection=0L
        var lastPublish=0L
        try {
            while(valid() && clock()<deadline) {
                if(upgrade!==u || muted.playerError!=null)return false
                val now=clock()
                if(isPrimary && now-lastPublish>=150L){publishBridge(u,reference);lastPublish=now}
                if(!muted.isPlaying || !reference.isPlaying) {
                    stableSince=null
                    delay(30);continue
                }
                val drift=muted.currentPosition-reference.currentPosition
                val normal=u.normalParameters
                if(SourceUpgradePlanner.aligned(muted.currentPosition,reference.currentPosition)) {
                    setMutedParameters(muted,u,normal,isPrimary)
                    if(SourceUpgradePlanner.buffered(muted.currentPosition,muted.bufferedPosition,normal.speed)) {
                        val since=stableSince ?: now.also { stableSince=it }
                        if(now-since>=SourceUpgradePlanner.STABLE_MS)return true
                    } else stableSince=null
                } else {
                    stableSince=null
                    if(now-lastCorrection>=SourceUpgradePlanner.CORRECTION_INTERVAL_MS) {
                        val speed=SourceUpgradePlanner.correctionSpeed(normal.speed,drift)
                        setMutedParameters(muted,u,PlaybackParameters(speed,normal.pitch),isPrimary)
                        debugPlayback("source_upgrade_clock_sync target="+(if(isPrimary)"primary" else "flac")+
                            " drift_ms=$drift speed=$speed muted=true")
                        lastCorrection=now
                    }
                }
                delay(30)
            }
            return false
        } finally {
            // Do not overwrite an external speed change or touch a released deck.
            if(upgrade===u) {
                if(isPrimary)restorePrimaryParameters(u)
                else setMutedParameters(muted,u,u.normalParameters,false)
            }
        }
    }

    fun recoverUpgradePrimary(replacement:MediaItem):Boolean {
        val u=upgrade ?: return false
        val player=primary ?: return false
        val current=deck ?: return false
        if(!u.committed || !u.bridgeAudible || !current.isPlaying || !sameUpgradeTarget(player,u))return false
        upgradeMutation=true
        try {
            player.replaceMediaItem(u.index,replacement)
            seekUpgradePrimary(player,u.index,current.currentPosition)
            player.prepare()
            player.playWhenReady=true
        } finally { upgradeMutation=false }
        debugPlayback("source_upgrade_recover_primary")
        return true
    }

    private fun seekUpgradePrimary(player:Player,index:Int,position:Long) {
        val at=position.coerceAtLeast(0L).let { if(player.duration>0)it.coerceAtMost(player.duration-1) else it }
        upgradeExpectedSeek=at
        upgradeSeekAt=clock()
        val previous=upgradeMutation
        upgradeMutation=true
        try { player.seekTo(index,at) } finally { upgradeMutation=previous }
    }

    private fun finishUpgrade(reason:String) {
        val completed=upgrade ?: return
        restorePrimaryParameters(completed)
        deck?.playbackParameters=completed.normalParameters
        upgrade=null
        upgradeJob=null
        upgradeExpectedSeek=null
        SourceUpgradeBridge.publish(null)
        clearDeck()
        onSourceUpgradeAudio(null)
        debugPlayback("source_upgrade_end_"+reason)
        onSourceUpgradeFinished(completed.original.mediaId,completed.index,reason)
    }

    private fun abortUpgrade(reason:String,alignPaused:Boolean=false) {
        val u=upgrade ?: return
        val player=primary
        if(alignPaused && u.committed && player!=null && player.currentMediaItemIndex==u.index &&
            player.currentMediaItem?.mediaId==u.original.mediaId) {
            deck?.let { current -> seekUpgradePrimary(player,u.index,current.currentPosition) }
        }
        val job=upgradeJob
        finishUpgrade(reason)
        job?.cancel()
    }

    private fun arm(player:ExoPlayer,candidate:Target) {
        activeMs=requestedMs
        activeAdaptive=adaptive
        adaptivePlan=null;planApplied=false;blendLinear=0f
        target=candidate
        if(activeAdaptive) {
            val duration=player.duration
            val max=activeMs
            analysisJob=analysisScope.launch {
                val plan=try{withContext(Dispatchers.IO){analyze(candidate.from,candidate.to,duration,max)}}
                catch(e:CancellationException){throw e}
                catch(_:Exception){AdaptiveFadePlanner.plan(max,null,null)}
                if(target==candidate && !planApplied)adaptivePlan=plan
            }
        }
        phase=DeckPhase.ARMING
        val current=deck ?: deckFactory().also { deck=it;it.addListener(deckListener) }
        current.playWhenReady=false
        current.volume=0f;deckGain=0f
        current.playbackParameters=player.playbackParameters
        current.skipSilenceEnabled=player.skipSilenceEnabled
        current.setMediaItems(listOf(candidate.to),0,0L)
        current.prepare()
        debugPlayback("crossfade_deck_armed")
    }

    private fun startFade(player:ExoPlayer,current:ExoPlayer,now:Long) {
        phase=DeckPhase.STARTING
        startedAt=now
        current.playbackParameters=player.playbackParameters
        current.skipSilenceEnabled=player.skipSilenceEnabled
        gains(1f,0f)
        current.play()
    }

    /** Keep the already-playing next track audible while the primary seeks into it. */
    private fun beginHandoff(player:Player,current:ExoPlayer) {
        phase=DeckPhase.HANDOFF
        handoffElapsed=0;blendElapsed=0
        handoffNormal=player.playbackParameters
        handoffExpected=null;handoffStableSince=null;handoffCorrectionAt=0L
        gains(0f,1f)
        alignPrimary(player,current,0L)
        debugPlayback("crossfade_handoff_wait")
    }

    private fun alignPrimary(player:Player,current:ExoPlayer,lead:Long) {
        val duration=player.duration.takeIf{it>0} ?: current.duration.takeIf{it>0}
        val wanted=(current.currentPosition+lead).coerceAtLeast(0L)
        val position=if(duration!=null)wanted.coerceAtMost(duration-1) else wanted
        expectedSeek=position
        seekAt=clock()
        seeking=true
        try { player.seekTo(position) } finally { seeking=false }
    }

    private fun setHandoffParameters(player:Player,parameters:PlaybackParameters) {
        handoffExpected=parameters
        if(player.playbackParameters!=parameters)player.playbackParameters=parameters
    }

    private fun handoffStep(player:ExoPlayer,current:ExoPlayer?,elapsed:Long,now:Long) {
        val expected=target
        if(current==null || expected==null || player.currentMediaItem!=expected.to ||
            player.currentMediaItemIndex!=expected.toIndex || current.playerError!=null ||
            player.playbackState==Player.STATE_IDLE || player.playbackState==Player.STATE_ENDED) {
            cancelFade("handoff_invalid");return
        }
        if(!intended(player)) {
            current.pause()
            // Align the paused session to the deck's last position before releasing it.
            alignPrimary(player,current,0L)
            clearDeck()
            return
        }
        if(!current.playWhenReady)current.play()
        handoffElapsed+=elapsed
        // A pending seek can clear synchronously; do not trust isPlaying until at least one tick.
        val pending=now-seekAt<120L
        val drift=player.currentPosition-current.currentPosition
        val normal=handoffNormal ?: current.playbackParameters
        if(phase==DeckPhase.BLENDING) {
            if(!player.isPlaying || pending || abs(drift)>CrossfadePlanner.ALIGN_TOLERANCE_MS) {
                phase=DeckPhase.HANDOFF;blendElapsed=0;handoffStableSince=null;gains(0f,1f)
            } else if(!current.isPlaying) {
                finishHandoff();return
            } else {
                blendElapsed+=elapsed
                val p=(blendElapsed.toFloat()/CrossfadePlanner.HANDOFF_MS).coerceIn(0f,1f)
                gains(FadeMath.handoff(p),FadeMath.handoff(1f-p))
                if(p>=1f)finishHandoff()
                return
            }
        }
        // Keep the incoming deck audible and adjust only the silent primary clock.
        when(CrossfadePlanner.handoff(player.isPlaying,current.isPlaying,drift,handoffElapsed,pending)) {
            HandoffAction.WAIT->{handoffStableSince=null;gains(0f,1f)}
            HandoffAction.ALIGN->{
                handoffStableSince=null
                if(now-handoffCorrectionAt>=CrossfadePlanner.HANDOFF_CORRECTION_MS) {
                    val speed=SourceUpgradePlanner.correctionSpeed(normal.speed,drift)
                    setHandoffParameters(player,PlaybackParameters(speed,normal.pitch))
                    handoffCorrectionAt=now
                    debugPlayback("crossfade_clock_sync drift_ms=$drift speed=$speed")
                }
            }
            HandoffAction.BLEND->{
                setHandoffParameters(player,normal)
                val ready=SourceUpgradePlanner.buffered(player.currentPosition,player.bufferedPosition,normal.speed)
                if(!ready)handoffStableSince=null
                else {
                    val since=handoffStableSince ?: now.also{handoffStableSince=it}
                    if(now-since>=CrossfadePlanner.HANDOFF_STABLE_MS) {
                        debugPlayback("crossfade_handoff_aligned drift_ms=$drift")
                        phase=DeckPhase.BLENDING;blendElapsed=0;gains(0f,1f)
                    }
                }
                if(phase==DeckPhase.HANDOFF && handoffElapsed>=CrossfadePlanner.HANDOFF_TIMEOUT_MS) {
                    debugPlayback("crossfade_handoff_buffer_timeout drift_ms=$drift")
                    finishHandoff()
                }
            }
            HandoffAction.SWITCH->{debugPlayback("crossfade_handoff_timeout_unaligned drift_ms=$drift");finishHandoff()}
            HandoffAction.FALLBACK->cancelFade("handoff_timeout_or_deck_stall")
        }
    }

    private fun finishHandoff() {
        clearDeck()
        debugPlayback("crossfade_handoff_done")
    }

    private fun clearDeck() {
        // Reset state before calling player APIs that can deliver reentrant callbacks.
        phase=DeckPhase.IDLE;target=null;expectedSeek=null
        analysisJob?.cancel();analysisJob=null;adaptivePlan=null;planApplied=false;activeAdaptive=false;blendLinear=0f
        activeMs=0;fadeWindowMs=0;handoffElapsed=0;blendElapsed=0
        val normal=handoffNormal
        val expected=handoffExpected
        handoffNormal=null;handoffExpected=null;handoffStableSince=null;handoffCorrectionAt=0L
        primary?.let { player ->
            if(normal!=null && expected!=null && player.playbackParameters==expected && expected!=normal)
                player.playbackParameters=normal
        }
        gains(1f,0f)
        deck?.let { it.pause();it.stop();it.clearMediaItems() }
        publishGains()
        updateTick()
    }

    private fun cancelFade(reason:String,block:Boolean=true) {
        if(phase==DeckPhase.IDLE)return
        if(block)primary?.let{blocked=it.currentMediaItemIndex to it.currentMediaItem}
        clearDeck()
        debugPlayback("crossfade_cancel_"+reason)
    }

    private val listener=object:Player.Listener {
        override fun onEvents(player:Player,events:Player.Events) {
            val switching=upgrade
            if(switching!=null) {
                if(!upgradeMutation) {
                    if(!player.playWhenReady || player.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
                        (player.playbackState==Player.STATE_IDLE && player.playerError==null)) {
                        deck?.pause()
                        abortUpgrade("pause_or_focus",alignPaused=player.playbackState!=Player.STATE_IDLE)
                    } else if(player.currentMediaItemIndex!=switching.index || player.currentMediaItem?.mediaId!=switching.original.mediaId ||
                        (events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) &&
                            player.playbackParameters!=(switching.expectedPrimaryParameters ?: switching.normalParameters)) ||
                        primary?.skipSilenceEnabled==true ||
                        (!switching.committed && events.contains(Player.EVENT_PLAYER_ERROR))) {
                        abortUpgrade("primary_changed")
                    }
                }
                publishGains()
                return
            }
            if(phase!=DeckPhase.IDLE) {
                if(!intended(player)) {
                    if(isHandoff()){deck?.pause();publishGains()}
                    else cancelFade("pause_or_focus",phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING)
                } else if(!player.isPlaying && (phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING)) {
                    cancelFade("primary_buffering")
                }
                if(events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                    if(isHandoff()) {
                        if(player.playbackParameters!=(handoffExpected ?: handoffNormal))cancelFade("speed_changed")
                    } else if(phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING)cancelFade("speed_changed")
                    else deck?.playbackParameters=player.playbackParameters
                }
                if(!isHandoff() && phase!=DeckPhase.IDLE &&
                    (nextTarget(player)!=target || player.repeatMode==Player.REPEAT_MODE_ONE))
                    cancelFade("queue_changed",false)
                if(events.contains(Player.EVENT_PLAYER_ERROR))cancelFade("primary_error")
                if((phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING) &&
                    deck?.skipSilenceEnabled!=primary?.skipSilenceEnabled)cancelFade("silence_setting_changed")
            }
            publishGains()
            updateTick()
        }

        override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int) {
            if(!playWhenReady && upgrade!=null && !upgradeMutation) {
                deck?.pause()
                abortUpgrade("paused",alignPaused=true)
            }
        }

        override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int) {
            val switching=upgrade
            if(switching!=null) {
                if(!upgradeMutation && (mediaItem?.mediaId!=switching.original.mediaId || reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason==Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT))abortUpgrade("track_changed")
                return
            }
            blocked=null
            if(phase==DeckPhase.IDLE)return
            val current=deck
            val player=primary
            val expected=target
            if(phase==DeckPhase.PLAYING && reason==Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                player!=null && current!=null && expected!=null && intended(player) && current.isPlaying &&
                player.currentMediaItemIndex==expected.toIndex && mediaItem==expected.to &&
                current.currentMediaItem==expected.to) {
                beginHandoff(player,current)
            } else cancelFade("transition_"+reason,false)
        }

        override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int) {
            val switching=upgrade
            if(switching!=null) {
                val expected=upgradeExpectedSeek
                if(upgradeMutation || (reason==Player.DISCONTINUITY_REASON_SEEK && expected!=null &&
                    clock()-upgradeSeekAt<500L && abs(newPosition.positionMs-expected)<=SourceUpgradePlanner.ALIGN_MS))return
                if(reason==Player.DISCONTINUITY_REASON_REMOVE && switching.committed &&
                    newPosition.mediaItem?.mediaId==switching.original.mediaId &&
                    newPosition.mediaItemIndex==switching.index && clock()-upgradeSeekAt<500L)return
                if(reason!=Player.DISCONTINUITY_REASON_INTERNAL && reason!=Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)
                    abortUpgrade("user_discontinuity")
                return
            }
            if(reason==Player.DISCONTINUITY_REASON_AUTO_TRANSITION || reason==Player.DISCONTINUITY_REASON_INTERNAL)return
            val expected=expectedSeek
            if(isHandoff() && reason==Player.DISCONTINUITY_REASON_SEEK &&
                (seeking || (expected!=null && clock()-seekAt<500L &&
                    abs(newPosition.positionMs-expected)<=CrossfadePlanner.ALIGN_TOLERANCE_MS))) {
                expectedSeek=null
                return
            }
            blocked=null
            cancelFade("discontinuity_"+reason,false)
        }
    }

    private val deckListener=object:Player.Listener {
        override fun onIsPlayingChanged(isPlaying:Boolean) {
            if(!isPlaying && phase==DeckPhase.PLAYING)cancelFade("deck_buffering")
            publishGains()
        }
        override fun onPlayerError(error:androidx.media3.common.PlaybackException) {
            if(upgrade!=null) {
                debugPlayback("source_upgrade_deck_error code="+error.errorCode)
                abortUpgrade("deck_error")
            } else cancelFade("deck_error")
        }
    }


}
