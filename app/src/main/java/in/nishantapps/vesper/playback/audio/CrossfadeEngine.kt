package `in`.nishantapps.vesper.playback.audio

import `in`.nishantapps.vesper.playback.debugPlayback
import `in`.nishantapps.vesper.core.diagnostics.ErrorReporter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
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
    const val HANDOFF_TIMEOUT_MS = 3_000L
    const val ALIGN_TOLERANCE_MS = 30L
    const val MAX_CORRECTIONS = 1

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
        corrections:Int, seekPending:Boolean):HandoffAction {
        if (!deckPlaying) return HandoffAction.FALLBACK
        if (!primaryPlaying || seekPending) {
            return if(elapsedMs >= HANDOFF_TIMEOUT_MS)HandoffAction.FALLBACK else HandoffAction.WAIT
        }
        if (abs(driftMs)<=ALIGN_TOLERANCE_MS) return HandoffAction.BLEND
        if (elapsedMs>=HANDOFF_TIMEOUT_MS || corrections>=MAX_CORRECTIONS) return HandoffAction.SWITCH
        return HandoffAction.ALIGN
    }
}

/** Same-track quality handoff is independent of the user's song crossfade setting. */
internal object SourceUpgradePlanner {
    const val ALIGN_MS=100L
    const val BLEND_MS=140L
    const val PREPARE_TIMEOUT_MS=15_000L
    const val RETURN_TIMEOUT_MS=12_000L
    const val MIN_REMAINING_MS=4_000L
    fun eligible(playing:Boolean,remaining:Long,skipSilence:Boolean):Boolean =
        playing && remaining>=MIN_REMAINING_MS && !skipSilence
    fun aligned(a:Long,b:Long)=abs(a-b)<=ALIGN_MS
    fun compatibleDuration(a:Long,b:Long)=a>0 && b>0 && abs(a-b)<=1_500L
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
    private val onSourceUpgradeAudio:(Player?)->Unit={}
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
    private var corrections=0
    private var seekAt=0L
    private var expectedSeek:Long?=null
    private var seeking=false
    private var lastTick=0L
    private var released=false
    private data class Upgrade(val original:MediaItem,val index:Int,val replacement:MediaItem,
        var committed:Boolean=false,var bridgeAudible:Boolean=false)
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
        handler.post(tick)
    }

    /** Freeze an audible overlap's duration; changes apply to the next transition. */
    fun updateCrossfade(seconds: Int, adaptiveMode:Boolean=false) {
        val next=seconds.coerceIn(0,MAX_CROSSFADE_SECONDS)*1000L
        if(next==requestedMs && adaptive==adaptiveMode)return
        requestedMs=next;adaptive=adaptiveMode
        if(upgrade==null && (phase==DeckPhase.ARMING || phase==DeckPhase.READY))cancelFade("setting_changed",false)
        blocked=null
    }

    fun release() {
        released=true
        abortUpgrade("release")
        analysisScope.cancel()
        handler.removeCallbacks(tick)
        primary?.removeListener(listener)
        cancelFade("release",false)
        deck?.let { it.removeListener(deckListener);it.release() }
        deck=null;primary=null
        onAudibleGains(0f,0f)
    }

    private val tick=object:Runnable {
        override fun run() {
            if(released)return
            val now=clock()
            val elapsed=(now-lastTick).coerceIn(0L,250L)
            lastTick=now
            try { step(now,elapsed) }
            catch(e:Exception) {
                ErrorReporter.report("playback","crossfade",e)
                cancelFade("exception")
            }
            if(!released)handler.postDelayed(this,if(phase==DeckPhase.IDLE)200L else 20L)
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
    fun upgradeCurrentSource(isVerified:(Player)->Boolean):Boolean {
        val player=primary ?: return false
        val item=player.currentMediaItem ?: return false
        if(upgrade!=null || phase in listOf(DeckPhase.STARTING,DeckPhase.PLAYING,DeckPhase.HANDOFF,DeckPhase.BLENDING) ||
            !SourceUpgradePlanner.eligible(player.isPlaying,player.duration-player.currentPosition,player.skipSilenceEnabled))return false
        if(phase!=DeckPhase.IDLE)cancelFade("quality_upgrade",false)
        val replacement=item.buildUpon().setTag(Any()).build()
        val u=Upgrade(item,player.currentMediaItemIndex,replacement)
        upgrade=u
        upgradeJob=analysisScope.launch {
            try { performUpgrade(player,u,isVerified) }
            catch(e:CancellationException){throw e}
            catch(e:Exception){ErrorReporter.report("playback","source_upgrade",e)}
            finally { if(upgrade===u)finishUpgrade("complete_or_unavailable") }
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
        // Distinct item identity keeps the source-quality registry separate from the primary.
        current.setMediaItems(listOf(u.original.buildUpon().setTag(Any()).build()),0,player.currentPosition)
        current.prepare()
        debugPlayback("source_upgrade_preparing")
        val prepareDeadline=clock()+SourceUpgradePlanner.PREPARE_TIMEOUT_MS
        while(current.playbackState!=Player.STATE_READY) {
            if(!sameUpgradeTarget(player,u) || !player.isPlaying || current.playerError!=null || clock()>=prepareDeadline)return
            delay(30)
        }
        if(!sameUpgradeTarget(player,u) || !isVerified(current) ||
            !SourceUpgradePlanner.compatibleDuration(player.duration,current.duration) ||
            player.duration-player.currentPosition<SourceUpgradePlanner.MIN_REMAINING_MS)return
        // Align while muted. If the versions cannot be aligned, do not disturb the Opus stream.
        var aligned=false
        var lead=120L
        repeat(3) {
            if(aligned)return@repeat
            if(!sameUpgradeTarget(player,u) || !player.isPlaying || current.playerError!=null)return
            current.pause()
            current.seekTo((player.currentPosition+lead).coerceAtMost(current.duration-1))
            val started=clock()
            current.play()
            while(!current.isPlaying) {
                if(!sameUpgradeTarget(player,u) || !player.isPlaying || current.playerError!=null || clock()>=prepareDeadline)return
                delay(20)
            }
            delay(80)
            val drift=current.currentPosition-player.currentPosition
            aligned=SourceUpgradePlanner.aligned(current.currentPosition,player.currentPosition)
            lead=(lead-drift).coerceIn(0L,750L)
            if(clock()-started>2_000L && !aligned)return
        }
        if(!aligned || !sameUpgradeTarget(player,u) || !isVerified(current) ||
            current.duration-current.currentPosition<SourceUpgradePlanner.MIN_REMAINING_MS ||
            current.bufferedPosition-current.currentPosition<1_000L)return
        debugPlayback("source_upgrade_blend_to_flac")
        val fadeStart=clock()
        while(true) {
            if(!sameUpgradeTarget(player,u) || !player.isPlaying || !current.isPlaying ||
                !SourceUpgradePlanner.aligned(current.currentPosition,player.currentPosition))return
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
            val at=current.currentPosition
            player.replaceMediaItem(u.index,u.replacement)
            seekUpgradePrimary(player,u.index,at)
            if(player.playbackState==Player.STATE_IDLE)player.prepare()
        } finally { upgradeMutation=false }
        debugPlayback("source_upgrade_primary_reload")
        val returnDeadline=clock()+SourceUpgradePlanner.RETURN_TIMEOUT_MS
        var nextPublish=0L
        var correctedAt=clock()
        var corrections=0
        var primaryLead=100L
        while(sameUpgradeTarget(player,u) && current.isPlaying) {
            val now=clock()
            if(now>=nextPublish){publishBridge(u,current);nextPublish=now+150}
            if(player.isPlaying && now-correctedAt>=120L) {
                if(SourceUpgradePlanner.aligned(player.currentPosition,current.currentPosition)) {
                    val start=clock()
                    while(sameUpgradeTarget(player,u) && current.isPlaying && player.isPlaying) {
                        if(!SourceUpgradePlanner.aligned(player.currentPosition,current.currentPosition))break
                        val mix=((clock()-start).toFloat()/SourceUpgradePlanner.BLEND_MS).coerceIn(0f,1f)
                        gains(mix,1f-mix)
                        if(mix>=1f){debugPlayback("source_upgrade_done");return}
                        delay(20)
                    }
                    gains(0f,1f)
                } else if(corrections<3 && now-correctedAt>=250L) {
                    corrections++
                    primaryLead=(primaryLead+current.currentPosition-player.currentPosition).coerceIn(-150L,750L)
                    seekUpgradePrimary(player,u.index,current.currentPosition+primaryLead)
                    correctedAt=now
                }
            }
            // Keep the verified deck audible during a slow reload. Its natural end
            // bounds this wait; don't introduce a gap merely because a timer expired.
            if(now>=returnDeadline && player.isPlaying && now-correctedAt>=2_000L) {
                seekUpgradePrimary(player,u.index,current.currentPosition+100L)
                correctedAt=now
            }
            delay(20)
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
        if(upgrade==null)return
        upgrade=null
        upgradeJob=null
        upgradeExpectedSeek=null
        SourceUpgradeBridge.publish(null)
        clearDeck()
        onSourceUpgradeAudio(null)
        debugPlayback("source_upgrade_end_"+reason)
    }

    private fun abortUpgrade(reason:String,alignPaused:Boolean=false) {
        val u=upgrade ?: return
        val player=primary
        if(alignPaused && u.committed && player!=null && player.currentMediaItemIndex==u.index &&
            player.currentMediaItem?.mediaId==u.original.mediaId) {
            deck?.let { current -> seekUpgradePrimary(player,u.index,current.currentPosition) }
        }
        upgradeJob?.cancel()
        finishUpgrade(reason)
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
        handoffElapsed=0;blendElapsed=0;corrections=0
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
        if(handoffElapsed>=CrossfadePlanner.HANDOFF_TIMEOUT_MS) {
            if(player.isPlaying && !pending)finishHandoff()
            else cancelFade("handoff_timeout")
            return
        }
        if(phase==DeckPhase.BLENDING) {
            if(!player.isPlaying || pending || abs(drift)>CrossfadePlanner.ALIGN_TOLERANCE_MS*2) {
                phase=DeckPhase.HANDOFF;blendElapsed=0;gains(0f,1f)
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
        // Allow a resumed or briefly buffering deck to become audible before abandoning it,
        // but never wait indefinitely on a muted primary.
        if(!current.isPlaying && !player.isPlaying && handoffElapsed<CrossfadePlanner.HANDOFF_TIMEOUT_MS)return
        when(CrossfadePlanner.handoff(player.isPlaying,current.isPlaying,drift,handoffElapsed,corrections,pending)) {
            HandoffAction.WAIT->gains(0f,1f)
            HandoffAction.ALIGN->{
                corrections++
                val lead=((now-seekAt).coerceIn(0L,150L)*player.playbackParameters.speed).toLong()
                alignPrimary(player,current,lead)
            }
            HandoffAction.BLEND->{phase=DeckPhase.BLENDING;blendElapsed=0;gains(0f,1f)}
            HandoffAction.SWITCH->{debugPlayback("crossfade_handoff_unaligned");finishHandoff()}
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
        activeMs=0;fadeWindowMs=0;handoffElapsed=0;blendElapsed=0;corrections=0
        gains(1f,0f)
        deck?.let { it.pause();it.stop();it.clearMediaItems() }
        publishGains()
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
                        events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) || primary?.skipSilenceEnabled==true ||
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
                    if(phase==DeckPhase.PLAYING || phase==DeckPhase.STARTING)cancelFade("speed_changed")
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
            if(upgrade!=null)abortUpgrade("deck_error") else cancelFade("deck_error")
        }
    }


}
