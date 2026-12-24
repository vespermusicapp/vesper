package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign

internal enum class LyricFont(val labelRes:Int,val androidFamily:String) {
    SANS(R.string.ui_sans,"sans-serif"), SERIF(R.string.ui_serif,"serif"), MONO(R.string.ui_mono,"monospace");
    val label:String get()=appText(labelRes)

    val family:FontFamily get()=when(this) {
        SANS->FontFamily.SansSerif
        SERIF->FontFamily.Serif
        MONO->FontFamily.Monospace
    }
}

internal enum class LyricAlignment(val labelRes:Int) {
    AUTO(R.string.ui_auto), START(R.string.ui_start), CENTER(R.string.ui_center), END(R.string.ui_end);
    val label:String get()=appText(labelRes)

    fun resolve(focused:Boolean):TextAlign=when(this) {
        AUTO->if(focused)TextAlign.Center else TextAlign.Start
        START->TextAlign.Start
        CENTER->TextAlign.Center
        END->TextAlign.End
    }
}

internal enum class LyricHighlight(val labelRes:Int,val argb:Int?) {
    WHITE(R.string.ui_original,null), ARTWORK(R.string.ui_artwork,null),
    GOLD(R.string.ui_gold,0xffffd58b.toInt()), ROSE(R.string.ui_rose,0xffffb4ca.toInt()),
    BLUE(R.string.ui_ice_blue,0xffaad9ff.toInt()), MINT(R.string.ui_mint,0xffa7ebd5.toInt());
    val label:String get()=appText(labelRes)

    fun color(ink:Color,accent:Color):Color=when(this) {
        WHITE->ink
        ARTWORK->accent
        else->Color(argb!!)
    }
}

/** Simple, version-tolerant storage with no network or timing settings. */
internal data class LyricsAppearance(
    val font:LyricFont=LyricFont.SANS,
    val size:Int=29,
    val alignment:LyricAlignment=LyricAlignment.AUTO,
    val blurTenths:Int=16,
    val highlight:LyricHighlight=LyricHighlight.WHITE,
    val showTranslation:Boolean=false,
    val showRomanization:Boolean=false,
    val showBackground:Boolean=true
) {
    val blur get()=blurTenths/10f
    fun focusedSize(short:Boolean)=if(short)(size-5).coerceAtLeast(16) else size+5
    fun encode()=listOf(font.name,size.toString(),alignment.name,blurTenths.toString(),highlight.name,showTranslation.toString(),showRomanization.toString(),showBackground.toString()).joinToString("|")
    companion object {
        fun decode(raw:String?):LyricsAppearance {
            val p=raw.orEmpty().split('|')
            return LyricsAppearance(
                LyricFont.entries.firstOrNull{it.name==p.getOrNull(0)} ?: LyricFont.SANS,
                (p.getOrNull(1)?.toIntOrNull() ?: 29).coerceIn(20,40),
                LyricAlignment.entries.firstOrNull{it.name==p.getOrNull(2)} ?: LyricAlignment.AUTO,
                (p.getOrNull(3)?.toIntOrNull() ?: 16).coerceIn(0,40),
                LyricHighlight.entries.firstOrNull{it.name==p.getOrNull(4)} ?: LyricHighlight.WHITE,
                p.getOrNull(5)=="true",p.getOrNull(6)=="true",p.getOrNull(7)!="false"
            )
        }
    }
}
