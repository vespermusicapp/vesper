package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.ui.localization.uiText

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.playback.*

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

val Ink = Color(0xfffcf7f3)
val Muted = Color(0xffc2b8bc)
val Accent: Color
    @Composable get() = MaterialTheme.colorScheme.primary
val Night = Color(0xff121016)

@Composable
fun ProviderIcon(source: Source, modifier: Modifier = Modifier, color:Color=Ink) {
    if(source==Source.LOCAL){ Icon(RecordIcons.Note,uiText(source.label),modifier,tint=color); return }
    if(source==Source.BOTH) {
        Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
            ProviderIcon(Source.SPOTIFY,Modifier.size(15.dp),color)
            Spacer(Modifier.width(2.dp)); ProviderIcon(Source.YOUTUBE,Modifier.size(15.dp),color)
        }; return
    }
    Icon(
        if(source==Source.SPOTIFY)RecordIcons.Spotify else RecordIcons.YouTube,
        uiText(source.label), modifier, tint=color
    )
}

private data class CoverDisplay(val image: ImageBitmap?, val loading: Boolean)

@Composable
fun Cover(record:Record,modifier:Modifier=Modifier, description:String?=null, scale:ContentScale=ContentScale.Crop,decodeSize:Dp?=null) {
    if(record.art!=0) {
        Image(painterResource(record.art),description,modifier,contentScale=scale);return
    }
    val context=LocalContext.current
    val uri=record.artUri?.takeIf { it.isNotBlank() }
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center) {
        val edge=with(LocalDensity.current) {
            artworkSizeBucket((decodeSize?.value ?: maxOf(maxWidth.value,maxHeight.value)).let {
                if(it.isFinite()) (it*density).toInt() else 512
            })
        }
        key(uri,edge) {
        val cached = remember(uri,edge) { CoverMemory.peek(uri,edge) }
        val display by produceState(CoverDisplay(cached, uri != null && cached == null), uri,edge) {
            if (cached == null && uri != null) {
                value = CoverDisplay(CoverMemory.load(context, uri,edge), false)
            }
        }
        // Cached artwork is immediate. Only pending requests animate.
        Box(Modifier.matchParentSize(), contentAlignment=Alignment.Center) {
            Crossfade(targetState=display, modifier=Modifier.matchParentSize(),
                animationSpec=tween(260), label="artwork reveal") { state ->
                if (state.image != null) {
                    Image(state.image,description,Modifier.fillMaxSize(),contentScale=scale)
                } else if (state.loading) {
                    GlassArtworkPlaceholder(record.colors, description, Modifier.fillMaxSize())
                } else {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(record.colors.ifEmpty { listOf(Night,Night) }
                        .let { if(it.size==1)it+Night else it })),contentAlignment=Alignment.Center) {
                        Icon(RecordIcons.Album,description,tint=Ink.copy(alpha=.6f),modifier=Modifier.fillMaxSize(.30f))
                    }
                }
            }
        }
        }
    }
}

/** Soft frosted material and a travelling three-dot pulse. No work once the image is ready. */
@Composable
private fun GlassArtworkPlaceholder(colors: List<Color>, description: String?, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "cover loading")
    val phase = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1150, easing = LinearEasing)), label = "dots")
    val tint = colors.firstOrNull() ?: Color(0xff665b70)
    val second = colors.getOrNull(1) ?: Color(0xffa49aaf)
    Box(modifier.hostPanel(12, .9f).semantics { contentDescription = description?.let { appText(R.string.ui_loading_value , (it).toString()) } ?: appText(R.string.ui_loading_artwork) },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val span = size.maxDimension.coerceAtLeast(1f)
            drawRect(Brush.radialGradient(listOf(tint.copy(alpha=.40f), Color.Transparent),
                center=Offset(size.width*.2f,size.height*.1f),radius=span*.82f))
            drawRect(Brush.radialGradient(listOf(second.copy(alpha=.23f),Color.Transparent),
                center=Offset(size.width*.83f,size.height*.85f),radius=span*.75f))
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.08f),Color.Transparent,Color.Black.copy(alpha=.10f))))
        }
        Canvas(Modifier.matchParentSize()) {
            val r = (size.minDimension*.045f).coerceAtMost(4.dp.toPx())
            val spacing = r*3.4f
            repeat(3) { i ->
                val wave = (sin((phase.value - i*.18f) * 2f * PI.toFloat()) + 1f) / 2f
                drawCircle(Ink.copy(alpha=.40f + .60f*wave), radius=r*(.78f+.22f*wave),
                    center=Offset(size.width/2f+(i-1)*spacing,size.height/2f-r*.9f*wave))
            }
        }
    }
}

@Composable
fun Headline(text:String,size:Int=40,modifier:Modifier=Modifier) { Text(text,modifier,color=Ink,fontSize=size.sp,fontWeight=FontWeight.Light,letterSpacing=(-1.6).sp,lineHeight=(size+2).sp) }
