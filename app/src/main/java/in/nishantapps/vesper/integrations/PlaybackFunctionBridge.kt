package `in`.nishantapps.vesper.integrations

import android.content.Context
import androidx.media3.common.Player

/** Main-thread-only reference to the existing session. Never creates a second player. */
internal object PlaybackFunctionBridge {
    var player: Player? = null
        private set
    fun attach(value: Player) { player=value }
    fun detach(value: Player) { if(player===value)player=null }
}

internal object AssistantAccess {
    private const val PREFS="assistant_access"
    private const val ENABLED="enabled"
    fun enabled(context:Context):Boolean =
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean(ENABLED,false)
    fun setEnabled(context:Context,enabled:Boolean) {
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putBoolean(ENABLED,enabled).apply()
    }
}

/** Queue inspection is deliberately limited to the current track and upcoming entries. */
internal fun assistantQueueRange(index:Int,count:Int):IntRange =
    if(index !in 0 until count) IntRange.EMPTY else index until minOf(count,index+20)
