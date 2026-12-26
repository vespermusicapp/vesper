package `in`.nishantapps.vesper.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Purpose-built 24dp outline glyphs for the audio controls, using Vesper's
 * rounded stroke language and inherited theme tint. */
internal object AudioIcons {
    private fun glyph(name:String,vararg paths:String):ImageVector {
        val b=ImageVector.Builder(name,24.dp,24.dp,24f,24f)
        paths.forEach { path->
            b.addPath(pathData=PathParser().parsePathString(path).toNodes(),
                stroke=SolidColor(Color.White),strokeLineWidth=1.8f,
                strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round)
        }
        return b.build()
    }

    val Streaming by lazy { glyph("AudioStreaming",
        "M3 8Q12 0.8 21 8 M6 12Q12 7 18 12 M9 16Q12 13 15 16 M12 20V20.2") }
    val Equalizer by lazy { glyph("AudioEqualizer",
        "M3 5H8 M12 5H21 M3 12H13 M17 12H21 M3 19H6 M10 19H21",
        "M10 3A2 2 0 1 0 10 7A2 2 0 1 0 10 3Z M15 10A2 2 0 1 0 15 14A2 2 0 1 0 15 10Z M8 17A2 2 0 1 0 8 21A2 2 0 1 0 8 17Z") }
    val Balance by lazy { glyph("StereoBalance",
        "M3 12H9 M15 12H21 M6 9L3 12L6 15 M18 9L21 12L18 15 M12 5V8 M12 16V19",
        "M12 9A3 3 0 1 0 12 15A3 3 0 1 0 12 9Z") }
    val Leveling by lazy { glyph("AudioLeveling",
        "M3 4H21 M3 20H21 M4 11V13 M8 8V16 M12 7V17 M16 9V15 M20 11V13") }
    val SkipSilence by lazy { glyph("SkipSilence",
        "M3 7V17 M6 9V15 M9 12H10 M14 12H15 M18 9V15 M21 7V17",
        "M10 4H14 M12 2L14 4L12 6") }
    val Crossfade by lazy { glyph("Crossfade",
        "M3 6H5C12 6 13 18 21 18 M3 18H5C12 18 13 6 21 6") }
    val AdaptiveCrossfade by lazy { glyph("AdaptiveCrossfade",
        "M3 7H5C12 7 13 17 21 17 M3 17H5C12 17 13 7 21 7 M17 2V5 M15.5 3.5H18.5") }
    val Speed by lazy { glyph("PlaybackSpeed",
        "M4 18A9 9 0 1 1 20 18 M12 12L17 7 M8 18H16 M5 12H6 M18 12H19 M12 5V6") }
    val Pitch by lazy { glyph("AudioPitch",
        "M10 17V5L18 3V15 M6 17A3 2 0 1 0 10 17A3 2 0 1 0 6 17Z M14 15A3 2 0 1 0 18 15A3 2 0 1 0 14 15Z",
        "M3 9V3 M1.5 4.5L3 3L4.5 4.5") }
    val Frequency by lazy { glyph("AudioFrequency",
        "M2 12C5 2 8 2 11 12S17 22 22 12 M2 20H22") }
    val Bandwidth by lazy { glyph("EqBandwidth",
        "M2 19H5C9 19 8 5 12 5S15 19 19 19H22 M5 12H8 M16 12H19 M6 10L8 12L6 14 M18 10L16 12L18 14") }
    val Gain by lazy { glyph("AudioGain",
        "M3 12H9 M6 9V15 M15 12H21 M2 5H22 M2 19H22") }
    val Preamp by lazy { glyph("AudioPreamp",
        "M3 9H7L12 5V19L7 15H3Z M18 5V18 M15 15L18 18L21 15") }
    val Output by lazy { glyph("AudioOutput",
        "M3 13V11A9 9 0 0 1 21 11V13 M3 12H5Q7 12 7 14V18Q7 20 5 20H3Z M21 12H19Q17 12 17 14V18Q17 20 19 20H21Z") }
}
