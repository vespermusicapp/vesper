package `in`.nishantapps.vesper.ui.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Full-width atmospheric wash, not a surface. Feather above the metadata and
 * blend continuously down behind the seek bar, transport and view controls.
 * Cached gradient brushes avoid an offscreen blur pass or a second artwork decode.
 */
internal fun Modifier.immersiveFooterSmoke(accent:Color,sideInset:Dp):Modifier=drawWithCache {
    val inset=sideInset.toPx()
    val feather=36.dp.toPx()
    val width=(size.width+2*inset).coerceAtLeast(1f)
    val height=(size.height+feather+24.dp.toPx()).coerceAtLeast(1f)
    val origin=Offset(-inset,-feather)
    val bounds=Size(width,height)
    val tint=lerp(accent,Color.Black,.36f)
    val veil=Brush.verticalGradient(
        0f to Color.Transparent,
        .13f to tint.copy(alpha=.09f),
        .35f to Color.Black.copy(alpha=.28f),
        .72f to Color.Black.copy(alpha=.59f),
        1f to Color.Black.copy(alpha=.86f),
        startY=origin.y,endY=origin.y+height)
    // Several broad, overlapping feathered clouds keep the hue diffuse,
    // without a card outline or a hard horizontal boundary.
    val upper=Brush.radialGradient(
        listOf(tint.copy(alpha=.28f),tint.copy(alpha=.09f),Color.Transparent),
        center=Offset(origin.x+width*.22f,origin.y+height*.44f),
        radius=minOf(width*.76f,height*.44f).coerceAtLeast(1f))
    val side=Brush.radialGradient(
        listOf(tint.copy(alpha=.16f),tint.copy(alpha=.045f),Color.Transparent),
        center=Offset(origin.x+width*.91f,origin.y+height*.47f),
        radius=minOf(width*.68f,height*.47f).coerceAtLeast(1f))
    val lower=Brush.radialGradient(
        listOf(tint.copy(alpha=.11f),Color.Transparent),
        center=Offset(origin.x+width*.49f,origin.y+height*.78f),
        radius=minOf(width*.68f,height*.40f).coerceAtLeast(1f))
    onDrawBehind {
        drawRect(veil,topLeft=origin,size=bounds)
        // The cloud radii are bounded to keep the top edge fully transparent.
        drawRect(upper,topLeft=origin,size=bounds)
        drawRect(side,topLeft=origin,size=bounds)
        drawRect(lower,topLeft=origin,size=bounds)
    }
}
