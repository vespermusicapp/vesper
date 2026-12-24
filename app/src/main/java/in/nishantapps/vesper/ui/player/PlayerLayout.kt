package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

/** The original vinyl design remains the default for existing installations. */
internal enum class PlayerLayout(val labelRes:Int,val descriptionRes:Int) {
    VINYL(R.string.ui_vinyl,R.string.ui_spinning_record_with_a_circular_seek_wheel),
    CLASSIC(R.string.ui_classic,R.string.ui_square_cover_artwork_and_a_linear_seek_bar),
    IMMERSIVE(R.string.ui_immersive,R.string.ui_focused_current_lyric_over_your_chosen_app_background)
    ;
    val label:String get()=appText(labelRes)
    val description:String get()=appText(descriptionRes)

    companion object {
        fun decode(saved:String?):PlayerLayout=entries.firstOrNull{it.name==saved} ?: VINYL
    }
}
