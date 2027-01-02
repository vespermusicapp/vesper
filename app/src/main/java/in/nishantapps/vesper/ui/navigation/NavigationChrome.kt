package `in`.nishantapps.vesper.ui.navigation

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.components.Accent
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource

@Composable
internal fun VesperWordmarkEmblem(modifier:Modifier=Modifier) {
    val accent=Accent
    val filter=remember(accent) {
        // Map original luminance to the animated artwork hue. Retain alpha, shadow
        // depth and specular highlights instead of using a flat Icon tint.
        val highlight=lerp(accent,Color.White,.30f)
        val r=highlight.red
        val g=highlight.green
        val b=highlight.blue
        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            .2126f*r,.7152f*r,.0722f*r,0f,0f,
            .2126f*g,.7152f*g,.0722f*g,0f,0f,
            .2126f*b,.7152f*b,.0722f*b,0f,0f,
            0f,0f,0f,1f,0f
        )))
    }
    Image(painter=painterResource(R.drawable.ic_vesper),contentDescription=null,
        modifier=modifier,colorFilter=filter)
}
