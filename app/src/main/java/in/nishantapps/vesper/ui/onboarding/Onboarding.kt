package `in`.nishantapps.vesper.ui.onboarding

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.localization.appText
import androidx.compose.ui.geometry.Rect

internal enum class TourGroup { HOME, MINI, PLAYER }
internal enum class TourTarget {
    SEARCH, LIBRARY, SETTINGS, MINI, PLAYER_MINIMIZE, PLAYER_LYRICS, PLAYER_QUEUE
}
internal data class TourStep(val target:TourTarget,val titleRes:Int,val detailRes:Int) {
    val title:String get()=appText(titleRes)
    val detail:String get()=appText(detailRes)
}
internal fun tourSteps(group:TourGroup):List<TourStep> = when(group) {
    TourGroup.HOME->listOf(
        TourStep(TourTarget.SEARCH,R.string.ui_find_your_music,R.string.ui_search_for_songs_albums_artists_and_playlists),
        TourStep(TourTarget.LIBRARY,R.string.ui_your_music_library,R.string.ui_find_your_saved_songs_playlists_listening_history_and_music_on),
        TourStep(TourTarget.SETTINGS,R.string.ui_make_vesper_yours,R.string.ui_choose_your_background_player_layout_lyrics_style_and_playback)
    )
    TourGroup.MINI->listOf(
        TourStep(TourTarget.MINI,R.string.ui_music_at_your_fingertips,R.string.ui_tap_or_swipe_up_to_open_the_player_swipe_left_or_right_to_chan)
    )
    TourGroup.PLAYER->listOf(
        TourStep(TourTarget.PLAYER_MINIMIZE,R.string.ui_a_player_that_moves_with_you,R.string.ui_swipe_down_to_return_to_the_mini_player_swipe_left_or_right_on),
        TourStep(TourTarget.PLAYER_LYRICS,R.string.ui_follow_the_lyrics,R.string.ui_open_lyrics_and_follow_along_when_synchronized_lyrics_are_avai),
        TourStep(TourTarget.PLAYER_QUEUE,R.string.ui_what_s_playing_next,R.string.ui_open_the_queue_to_see_upcoming_songs_add_music_or_change_their)
    )
}

internal data class TourProgress(val completed:Set<TourGroup> = emptySet(),val skipped:Boolean=false) {
    fun canShow(group:TourGroup)=!skipped && group !in completed
    fun finish(group:TourGroup)=copy(completed=completed+group)
    fun skip()=TourProgress(skipped=true)
    fun encode()=if(skipped)"SKIPPED" else completed.sortedBy{it.ordinal}.joinToString(","){it.name}
    companion object {
        fun decode(raw:String?)=if(raw=="SKIPPED")TourProgress(skipped=true)
        else TourProgress(raw.orEmpty().split(',').mapNotNull { name->TourGroup.entries.firstOrNull{it.name==name} }.toSet())
    }
}
internal fun tourCardY(target:Rect,top:Float,bottom:Float,cardHeight:Float,gap:Float):Float {
    val below=bottom-target.bottom-gap
    val above=target.top-top-gap
    val preferred=if(below>=cardHeight || below>=above)target.bottom+gap else target.top-gap-cardHeight
    return preferred.coerceIn(top,(bottom-cardHeight).coerceAtLeast(top))
}
