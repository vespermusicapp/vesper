package `in`.nishantapps.vesper.ui.theme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import `in`.nishantapps.vesper.R

internal const val STARTUP_MAX_WAIT_MS=4_000L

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
    val entrance=remember { Animatable(0f) }
    val latestFinished by rememberUpdatedState(onFinished)
    LaunchedEffect(reduced) {
        if(reduced)entrance.snapTo(1f)
        else entrance.animateTo(1f,tween(650,easing=FastOutSlowInEasing))
    }
    LaunchedEffect(reveal,reduced) {
        if(reveal) {
            if(reduced)opacity.snapTo(0f)
            else opacity.animateTo(0f,tween(420,easing=FastOutSlowInEasing))
            latestFinished()
        }
    }
    BackHandler(enabled=true) { }
    Box(Modifier.fillMaxSize()
        .graphicsLayer { alpha=opacity.value }
        .background(Color.Black)
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }.clearAndSetSemantics { contentDescription="Vesper is loading" },
        contentAlignment=Alignment.Center) {
        Image(painterResource(R.drawable.ic_vesper),contentDescription=null,
            modifier=Modifier.size(192.dp).graphicsLayer {
                val scale=1f+entrance.value*.07f
                scaleX=scale;scaleY=scale
                rotationZ=if(reduced)0f else -4f*(1f-entrance.value)
            })
    }
}
