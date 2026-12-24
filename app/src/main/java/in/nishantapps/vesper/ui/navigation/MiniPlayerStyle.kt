package `in`.nishantapps.vesper.ui.navigation

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

internal enum class MiniPlayerStyle(val labelRes:Int,val descriptionRes:Int,val height:Int,val radius:Int,val margin:Int) {
    CAPSULE(R.string.ui_floating_capsule,R.string.ui_original_glass_player_with_play_and_next,64,32,18),
    COMPACT(R.string.ui_compact_bar,R.string.ui_smaller_player_with_artwork_and_play_pause,52,18,12),
    ARTWORK(R.string.ui_artwork_card,R.string.ui_larger_cover_full_transport_controls_and_progress,156,28,18);
    val label:String get()=appText(labelRes)
    val description:String get()=appText(descriptionRes)


    // A floating mini-player should never become a full-width tablet toolbar.
    val maxWidth get()=when(this) {
        CAPSULE -> 480
        COMPACT -> 400
        ARTWORK -> 520
    }

    val albumClearance get()=height+14
    companion object {
        fun decode(saved:String?):MiniPlayerStyle=entries.firstOrNull{it.name==saved} ?: CAPSULE
    }
}
