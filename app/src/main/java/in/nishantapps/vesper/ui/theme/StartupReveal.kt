package `in`.nishantapps.vesper.ui.theme

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import `in`.nishantapps.vesper.R

internal const val STARTUP_MAX_WAIT_MS=4_000L

private fun stage(progress:Float,start:Float,end:Float):Float =
    FastOutSlowInEasing.transform(((progress-start)/(end-start)).coerceIn(0f,1f))

/**
 * One bounded animation clock, with draw/layer-only updates. Home remains
 * mounted underneath and readiness, not a fixed splash timer, gates exit.
 */
@Composable
internal fun StartupLogo(reveal:Boolean,onFinished:()->Unit) {
    val context=LocalContext.current
    val reduced=remember(context) {
        runCatching {
            android.provider.Settings.Global.getFloat(context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0f
        }.getOrDefault(false)
    }
    val opacity=remember { Animatable(1f) }
    val entrance=remember { Animatable(if(reduced)1f else 0f) }
    val latestFinished by rememberUpdatedState(onFinished)
    LaunchedEffect(reduced) {
        if(reduced)entrance.snapTo(1f)
        else entrance.animateTo(1f,tween(850,easing=LinearEasing))
    }
    LaunchedEffect(reveal,reduced) {
        if(reveal) {
            // Complete the short brand reveal if Home arrives early. No extra
            // hold or repeating loader once the real content is ready.
            if(!reduced)snapshotFlow { entrance.value }.first { it>=1f }
            if(reduced)opacity.snapTo(0f)
            else opacity.animateTo(0f,tween(420,easing=FastOutSlowInEasing))
            latestFinished()
        }
    }
    BackHandler(enabled=true) { }
    BoxWithConstraints(Modifier.fillMaxSize()
        .graphicsLayer { alpha=opacity.value }
        .background(Color.Black)
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }.clearAndSetSemantics { contentDescription=appText(R.string.ui_vesper_is_loading) },
        contentAlignment=Alignment.Center) {
        // Keep the horizontal lockup inside compact phones and small displays.
        val brandWidth=(maxWidth-24.dp).coerceIn(1.dp,280.dp)
        val initialSize=minOf(192.dp,brandWidth*.80f,maxHeight*.72f)
        val finalSize=minOf(brandWidth*.35f,initialSize)
        val wordWidth=brandWidth*.59f
        val gap=brandWidth*.015f
        val finalOffset=-(wordWidth+gap)/2
        val wordSize=(brandWidth.value*.167f).coerceAtMost(46f).sp
        Box(Modifier.width(brandWidth).height(initialSize),contentAlignment=Alignment.Center) {
            // Soft warm highlight uses the icon's existing rose/peach palette.
            Canvas(Modifier.size(initialSize).graphicsLayer {
                val p=stage(entrance.value,.12f,.72f)
                translationX=finalOffset.toPx()*p
                val s=1f-.36f*p
                scaleX=s;scaleY=s
                alpha=if(reduced)0f else .52f*stage(entrance.value,0f,.45f)*(1f-.7f*p)
            }) {
                drawCircle(Brush.radialGradient(
                    listOf(Color(0x665D294C),Color(0x284B263E),Color.Transparent),
                    center=center,radius=size.minDimension*.5f))
            }
            Image(painterResource(R.drawable.ic_vesper),contentDescription=null,
                modifier=Modifier.size(initialSize).graphicsLayer {
                    val p=stage(entrance.value,.12f,.72f)
                    val settle=stage(entrance.value,0f,.25f)
                    val base=1f+.035f*settle
                    val end=finalSize.value/initialSize.value
                    val s=base+(end-base)*p
                    scaleX=s;scaleY=s
                    translationX=finalOffset.toPx()*p
                    rotationZ=if(reduced)0f else -5f*settle*(1f-p)
                })
            Box(Modifier.align(Alignment.CenterEnd).width(wordWidth).height(finalSize)
                .clipToBounds(),contentAlignment=Alignment.CenterStart) {
                BasicText(stringResource(R.string.ui_vesper),style=TextStyle(
                    color=Color(0xFFF5F0F3),fontSize=wordSize,fontWeight=FontWeight.SemiBold,
                    letterSpacing=(-1).sp,textAlign=TextAlign.Start),
                    maxLines=1,softWrap=false,
                    modifier=Modifier.graphicsLayer {
                        val p=stage(entrance.value,.32f,.86f)
                        alpha=p
                        translationX=-size.width*.30f*(1f-p)
                    })
            }
            // A single sheen across a fine underline, not a simulated progress bar.
            Canvas(Modifier.align(Alignment.BottomCenter)
                .offset(y=-(initialSize-finalSize)/2+3.dp)
                .width(brandWidth*.90f).height(1.dp)) {
                if(!reduced) {
                    val p=stage(entrance.value,.55f,1f)
                    val fade=stage(entrance.value,.45f,.66f)*(1f-stage(entrance.value,.88f,1f))
                    if(fade>0f) {
                        val x=size.width*p
                        val half=size.width*.25f
                        drawRect(brush=Brush.horizontalGradient(
                            colors=listOf(Color.Transparent,Color(0xFFF5BBBD),Color.Transparent),
                            startX=x-half,endX=x+half),alpha=fade*.75f,
                            topLeft=Offset.Zero,size=Size(size.width,size.height))
                    }
                }
            }
        }
    }
}
