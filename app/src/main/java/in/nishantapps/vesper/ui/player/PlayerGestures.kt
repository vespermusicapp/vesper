package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.localization.appText
import kotlin.math.*

internal enum class PlayerGesture(val labelRes:Int,val detailRes:Int) {
    NEXT(R.string.ui_swipe_left,R.string.ui_next_song_artwork_or_song_details),
    PREVIOUS(R.string.ui_swipe_right,R.string.ui_previous_song_artwork_or_song_details),
    MINIMIZE(R.string.ui_swipe_down,R.string.ui_minimize_artwork_song_details_or_header),
    LIKE(R.string.ui_double_tap_artwork,R.string.ui_like_or_unlike_the_current_song),
    EXPAND(R.string.ui_swipe_up_on_mini_player,R.string.ui_open_full_player),
    MINI_NEXT(R.string.ui_mini_player_swipe_left,R.string.ui_next_song),
    MINI_PREVIOUS(R.string.ui_mini_player_swipe_right,R.string.ui_previous_song),
    DISMISS(R.string.ui_mini_player_swipe_down,R.string.ui_stop_playback_and_dismiss)
;
    val label:String get()=appText(labelRes)
    val detail:String get()=appText(detailRes)
}

internal data class PlayerGesturePreferences(val mask:Int=255) {
    fun enabled(gesture:PlayerGesture)=mask and (1 shl gesture.ordinal)!=0
    fun with(gesture:PlayerGesture,enabled:Boolean):PlayerGesturePreferences {
        val bit=1 shl gesture.ordinal
        return copy(mask=if(enabled)mask or bit else mask and bit.inv())
    }
    companion object {
        fun decode(mask:Int)=PlayerGesturePreferences(mask and 255)
    }
}

internal fun swipeDirection(dx:Float,dy:Float,threshold:Float):PlayerGesture? {
    if(abs(dx)>=threshold && abs(dx)>abs(dy)*1.25f)
        return if(dx<0)PlayerGesture.NEXT else PlayerGesture.PREVIOUS
    if(abs(dy)>=threshold && abs(dy)>abs(dx)*1.25f)
        return if(dy>0)PlayerGesture.MINIMIZE else PlayerGesture.EXPAND
    return null
}

internal fun isVinylSeekRing(x:Float,y:Float,width:Float,height:Float):Boolean {
    val side=min(width,height)
    val distance=hypot(x-width/2,y-height/2)
    return side>0 && distance>=side*.40f && distance<=side*.56f
}
