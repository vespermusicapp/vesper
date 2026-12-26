package `in`.nishantapps.vesper.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Playback and video UI share a process. A foreground video owns the speculative
 * decoder/network budget until it is closed; audio already playing must not be stopped. */
internal object PlaybackWorkPriority {
    private val _videoActive=MutableStateFlow(false)
    val videoActive=_videoActive.asStateFlow()
    fun video(active:Boolean) { _videoActive.value=active }
}

/** Require an ordinary target to remain unchanged for a dwell period. Explicit
 * policy/key changes (e.g. offline, saver, track switch) apply immediately. */
internal class StablePlaybackTarget<K,T>(private val dwellMs:Long=3_000L) {
    private var key:K?=null
    private var current:T?=null
    private var pending:T?=null
    private var pendingAt=0L

    fun update(newKey:K,target:T,now:Long,immediate:Boolean=false):T {
        val previous=current
        if(previous==null || key!=newKey || immediate) {
            key=newKey;current=target;pending=null;return target
        }
        if(target==previous){pending=null;return previous}
        if(pending!=target || now<pendingAt){pending=target;pendingAt=now;return previous}
        if(now-pendingAt<dwellMs)return previous
        current=target;pending=null;return target
    }
    fun reset(){key=null;current=null;pending=null}
}
