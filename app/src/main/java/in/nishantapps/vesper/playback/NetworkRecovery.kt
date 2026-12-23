package `in`.nishantapps.vesper.playback

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal const val NETWORK_RECOVERY_KEY="network_recovery"

internal enum class RecoveryFailure { TRANSIENT, EXPIRED_MEDIA, MEDIA_FORMAT, TERMINAL }

/** Classify only known transport failures. Never infer retry eligibility from
 * provider messages, generic IO errors or access denials. Explicit player
 * format failures may try another representation, but never the same one. */
@UnstableApi
internal fun recoveryFailure(error:Throwable):RecoveryFailure {
    val causes=generateSequence(error){it.cause}.take(16).toList()
    if(causes.any{it is RemoteAudioUnavailable || it is javax.net.ssl.SSLException ||
        it is java.security.cert.CertificateException || it is kotlinx.coroutines.CancellationException ||
        it is InterruptedException})return RecoveryFailure.TERMINAL
    val status=causes.filterIsInstance<MediaHttpFailure>().firstOrNull()?.status
        ?: causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
    if(status!=null)return when(status) {
        // Preserve the existing one-time media URL refresh, not account retry.
        403,410 -> RecoveryFailure.EXPIRED_MEDIA
        408,500,502,503,504 -> RecoveryFailure.TRANSIENT
        else -> RecoveryFailure.TERMINAL
    }
    val flac=causes.filterIsInstance<AuthorizedFlacFailure>().firstOrNull()
    if(flac!=null)return if(flac.reason in setOf("connection","read_failed","truncated",
            "http_408","http_500","http_502","http_503","http_504"))
        RecoveryFailure.TRANSIENT else RecoveryFailure.TERMINAL
    if(causes.any{it is MediaTransientFailure || it is SocketTimeoutException ||
        it is UnknownHostException || it is ConnectException || it is NoRouteToHostException ||
        it is SocketException})return RecoveryFailure.TRANSIENT
    val codes=causes.mapNotNull{when(it){
        is PlaybackException -> it.errorCode
        is androidx.media3.datasource.DataSourceException -> it.reason
        else -> null
    }}
    return when {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED in codes ||
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT in codes -> RecoveryFailure.TRANSIENT
        codes.any{it in setOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)} -> RecoveryFailure.MEDIA_FORMAT
        else -> RecoveryFailure.TERMINAL
    }
}

internal class NetworkRetryBudget {
    companion object {
        const val WINDOW_MS=120_000L
        const val STABLE_PLAYBACK_MS=30_000L
        private val DELAYS=longArrayOf(1_000,3_000,8_000)
    }
    var attempts=0
        private set
    var deadline=0L
        private set
    private var expiredRefreshUsed=false
    private var stableSince:Long?=null

    fun plan(failure:RecoveryFailure,now:Long):Long? {
        stableSince=null
        if(failure==RecoveryFailure.TERMINAL || attempts>=DELAYS.size ||
            (failure==RecoveryFailure.EXPIRED_MEDIA && expiredRefreshUsed))return null
        if(deadline==0L)deadline=now+WINDOW_MS
        if(now>=deadline)return null
        return (now+DELAYS[attempts]).takeIf{it<deadline}
    }
    fun consume(failure:RecoveryFailure,now:Long):Boolean {
        if(now>=deadline || attempts>=DELAYS.size || failure==RecoveryFailure.TERMINAL ||
            (failure==RecoveryFailure.EXPIRED_MEDIA && expiredRefreshUsed))return false
        attempts++
        if(failure==RecoveryFailure.EXPIRED_MEDIA)expiredRefreshUsed=true
        return true
    }
    fun playback(playing:Boolean,now:Long) {
        if(!playing){stableSince=null;return}
        val since=stableSince ?: now.also{stableSince=it}
        if(now-since>=STABLE_PLAYBACK_MS)reset()
    }
    fun reset(){attempts=0;deadline=0;expiredRefreshUsed=false;stableSince=null}
}

/** All player and scheduling operations are on the player's application
 * looper. No polling while offline: wait for a default-network callback or
 * the absolute deadline. The pending request never sets playWhenReady. */
@UnstableApi
internal class NetworkRecovery(
    private val player:Player,
    private val connected:()->Boolean,
    private val enabled:()->Boolean,
    private val validAccount:(MediaItem,Long)->Boolean,
    private val revision:()->Long,
    private val retry:(MediaItem,Int,Long)->Unit,
    private val now:()->Long=SystemClock::elapsedRealtime,
    private val lowerQuality:(MediaItem,RecoveryFailure)->MediaItem?={_,_->null}
):Player.Listener {
    private val handler=Handler(player.applicationLooper)
    private val budget=NetworkRetryBudget()
    private data class Pending(val item:MediaItem,val index:Int,val position:Long,
        val revision:Long,val error:PlaybackException,val failure:RecoveryFailure,val notBefore:Long,
        val replacement:MediaItem?)
    private var pending:Pending?=null
    private var mutating=false
    private var closed=false
    private val wake=Runnable{attempt()}
    init{player.addListener(this)}

    fun request(error:PlaybackException):Boolean {
        if(closed || !enabled() || !player.playWhenReady)return false
        val item=player.currentMediaItem ?: return false
        if(item.localConfiguration?.uri?.scheme!="vesper-yt" || player.isCurrentMediaItemLive)return false
        val rev=revision()
        if(!validAccount(item,rev))return false
        if(pending?.error===error)return true
        cancel(false)
        val failure=recoveryFailure(error)
        val replacement=if(failure==RecoveryFailure.TRANSIENT || failure==RecoveryFailure.MEDIA_FORMAT)
            lowerQuality(item,failure) else null
        if(failure==RecoveryFailure.MEDIA_FORMAT && replacement==null)return false
        val at=budget.plan(failure,now()) ?: return false
        pending=Pending(item,player.currentMediaItemIndex,player.currentPosition.coerceAtLeast(0),rev,error,failure,at,replacement)
        debugPlayback("network_recovery_pending attempt="+(budget.attempts+1))
        schedule()
        return true
    }
    private fun current(p:Pending)=!closed && enabled() && player.playWhenReady &&
        player.playerError===p.error && player.currentMediaItem==p.item &&
        player.currentMediaItemIndex==p.index && validAccount(p.item,p.revision)
    fun networkChanged() { pending?.let{if(!enabled())cancel(false) else schedule()} }
    private fun schedule() {
        handler.removeCallbacks(wake)
        val p=pending ?: return
        // onPlayerError can be delivered just before playerError becomes visible;
        // defer the validity check until the posted task runs.
        val clock=now()
        val whenMs=if(connected())minOf(budget.deadline,maxOf(clock,p.notBefore)) else budget.deadline
        handler.postDelayed(wake,(whenMs-clock).coerceAtLeast(0))
    }
    private fun attempt() {
        val p=pending ?: return
        val clock=now()
        if(!current(p) || clock>=budget.deadline){cancel(false);return}
        if(!connected() || clock<p.notBefore){schedule();return}
        if(!budget.consume(p.failure,clock)){cancel(false);return}
        pending=null
        mutating=true
        try {
            debugPlayback("network_recovery_attempt number="+budget.attempts)
            retry(p.replacement ?: p.item,p.index,p.position)
        } catch(_:Exception) {
            debugPlayback("network_recovery_action_failed")
        } finally {mutating=false}
    }
    private fun cancel(reset:Boolean) {
        handler.removeCallbacks(wake)
        if(pending!=null)debugPlayback("network_recovery_cancelled")
        pending=null
        if(reset)budget.reset()
    }
    /** A healthy sustained run, not simply STATE_READY, replenishes the budget. */
    fun checkpoint(){budget.playback(player.isPlaying,now());pending?.let{if(!current(it))cancel(false)}}
    override fun onIsPlayingChanged(isPlaying:Boolean){budget.playback(isPlaying,now())}
    override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int){
        if(!mutating && !playWhenReady)cancel(false)
    }
    override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int) {
        if(!mutating)cancel(true)
    }
    override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int) {
        if(!mutating && reason==Player.DISCONTINUITY_REASON_SEEK)cancel(true)
    }
    override fun onTimelineChanged(timeline:androidx.media3.common.Timeline,reason:Int) {
        if(!mutating && reason==Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)cancel(true)
    }
    override fun onEvents(player:Player,events:Player.Events) {
        if(!mutating)pending?.let{if(!current(it))cancel(false)}
    }
    fun close(){closed=true;cancel(true);player.removeListener(this)}
}
