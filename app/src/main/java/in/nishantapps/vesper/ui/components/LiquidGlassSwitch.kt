package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Compact Vesper glass toggle: a translucent track, quiet specular highlights
 * and a light-refracting-looking thumb. The resting indicator and tap/drag
 * semantics remain clear without allocating a runtime shader on every drag frame.
 */
@Composable
internal fun LiquidGlassSwitch(checked:Boolean,onCheckedChange:(Boolean)->Unit,modifier:Modifier=Modifier) {
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val dragged by interaction.collectIsDraggedAsState()
    val active by animateFloatAsState(if(pressed || dragged)1f else 0f,
        spring(dampingRatio=.83f,stiffness=Spring.StiffnessMedium),label="switch glass press")
    val expansion=active.coerceIn(0f,1f)
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    val target=if(checked xor rtl)1f else 0f
    val density=LocalDensity.current
    val travel=with(density){26.dp.toPx()}
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(target) }
    LaunchedEffect(target,dragging) {
        if(!dragging) animate(dragPosition,target,
            animationSpec=spring(dampingRatio=.82f,stiffness=Spring.StiffnessMediumLow)) { value,_ ->
            if(!dragging) dragPosition=value.coerceIn(0f,1f)
        }
    }
    val accent=Accent
    val selected by animateFloatAsState(if(checked)1f else 0f,tween(200),label="switch selection")
    val amount=selected.coerceIn(0f,1f)
    val trackColor by animateColorAsState(if(checked)accent.copy(alpha=.25f) else Ink.copy(alpha=.075f),
        tween(200),label="switch track tint")
    val thumbColor by animateColorAsState(if(checked)lerp(accent,Ink,.37f) else lerp(Ink,Night,.24f),
        tween(200),label="switch thumb tint")
    val currentChecked by rememberUpdatedState(checked)
    val currentChange by rememberUpdatedState(onCheckedChange)
    val currentRtl by rememberUpdatedState(rtl)
    val dragState=rememberDraggableState { delta ->
        dragPosition=(dragPosition+delta/travel).coerceIn(0f,1f)
    }
    // 68 x 48 dp hit area despite a narrower visible track.
    Box(modifier.size(width=68.dp,height=48.dp)
        .adaptiveFocusOutline(26)
        .toggleable(value=checked,interactionSource=interaction,indication=null,
            role=Role.Switch,onValueChange=onCheckedChange)
        .draggable(state=dragState,orientation=Orientation.Horizontal,interactionSource=interaction,
            onDragStarted={dragging=true},
            onDragStopped={
                val next=(dragPosition>=.5f) xor currentRtl
                if(next!=currentChecked)currentChange(next)
                dragging=false
            }),contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val trackW=56.dp.toPx()
            val trackH=28.dp.toPx()
            val origin=Offset((size.width-trackW)/2,(size.height-trackH)/2)
            val dims=Size(trackW,trackH)
            val corner=CornerRadius(trackH/2)
            // Dark glass underlayer makes the switch legible on moving album backgrounds.
            drawRoundRect(Night.copy(alpha=.36f),origin,dims,corner)
            drawRoundRect(Brush.verticalGradient(listOf(
                lerp(trackColor,Color.White.copy(alpha=.17f),.29f),
                trackColor,lerp(trackColor,Color.Black.copy(alpha=.20f),.22f)),
                startY=origin.y,endY=origin.y+trackH),origin,dims,corner)
            drawRoundRect(Brush.linearGradient(listOf(
                Color.White.copy(alpha=.42f),accent.copy(alpha=.14f+.20f*amount),
                Color.White.copy(alpha=.09f)),start=origin,end=origin+Offset(trackW,trackH)),
                origin,dims,corner,style=Stroke(.85.dp.toPx()))
            val inner=1.6.dp.toPx()
            drawRoundRect(Color.White.copy(alpha=.065f),origin+Offset(inner,inner),
                Size(trackW-inner*2,trackH-inner*2),CornerRadius(trackH/2-inner),
                style=Stroke(.7.dp.toPx()))

            val w=(22f+5f*expansion).dp.toPx()
            val h=(22f+2f*expansion).dp.toPx()
            val x=size.width/2+(dragPosition-.5f)*travel
            val y=size.height/2
            val thumb=Offset(x-w/2,y-h/2)
            val thumbSize=Size(w,h)
            val radius=CornerRadius(h/2)
            drawRoundRect(Color.Black.copy(alpha=.32f),thumb+Offset(0f,1.6.dp.toPx()),thumbSize,radius)
            drawRoundRect(Brush.verticalGradient(listOf(
                lerp(thumbColor,Color.White,.64f),thumbColor,lerp(thumbColor,Night,.13f)),
                startY=thumb.y,endY=thumb.y+h),thumb,thumbSize,radius)
            drawRoundRect(Brush.linearGradient(listOf(
                Color.White.copy(alpha=.94f),Color.White.copy(alpha=.28f),
                lerp(accent,Color.White,.35f).copy(alpha=.65f)),
                start=thumb,end=thumb+Offset(w,h)),thumb,thumbSize,radius,style=Stroke(.85.dp.toPx()))
            val shine=2.dp.toPx()
            drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.42f),
                Color.Transparent,Color.Transparent),startY=thumb.y+shine,endY=thumb.y+h-shine),
                thumb+Offset(shine,shine),Size(w-shine*2,h-shine*2),CornerRadius(h/2-shine),
                style=Stroke(.7.dp.toPx()))

            // Check and dash encode the state independently of the artwork hue.
            val sw=1.7.dp.toPx()
            val glyph=Night.copy(alpha=.82f)
            if(amount<.999f)drawLine(glyph.copy(alpha=.55f*(1f-amount)),
                Offset(x-3.dp.toPx(),y),Offset(x+3.dp.toPx(),y),sw,StrokeCap.Round)
            if(amount>.001f) {
                val mark=glyph.copy(alpha=.85f*amount)
                drawLine(mark,Offset(x-4.dp.toPx(),y-.1.dp.toPx()),Offset(x-1.dp.toPx(),y+3.dp.toPx()),sw,StrokeCap.Round)
                drawLine(mark,Offset(x-1.dp.toPx(),y+3.dp.toPx()),Offset(x+4.3.dp.toPx(),y-3.dp.toPx()),sw,StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun rememberSwitchLens(centerDp:Float,widthDp:Float,heightDp:Float,amount:Float,centerYDp:Float=24f):RenderEffect? {
    val density=LocalDensity.current.density
    return remember(centerDp,widthDp,heightDp,amount,density,centerYDp) {
        if(Build.VERSION.SDK_INT<33 || amount<.01f)null
        else runCatching {
            switchLensEffect(centerDp*density,centerYDp*density,widthDp*density,heightDp*density,amount,density)
        }.getOrNull()
    }
}

@RequiresApi(33)
private fun switchLensEffect(x:Float,y:Float,width:Float,height:Float,amount:Float,density:Float):RenderEffect {
    val shader=android.graphics.RuntimeShader(SWITCH_LENS_SHADER)
    shader.setFloatUniform("center",x,y)
    shader.setFloatUniform("extent",width/2,height/2)
    shader.setFloatUniform("amount",amount)
    shader.setFloatUniform("rim",4f*density)
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"track").asComposeRenderEffect()
}

private const val SWITCH_LENS_SHADER="""
uniform shader track;
uniform float2 center;
uniform float2 extent;
uniform float amount;
uniform float rim;
half4 main(float2 p) {
    float2 local = p-center;
    float radius = extent.y;
    float axis = max(0.0,extent.x-radius);
    float2 v = local-float2(clamp(local.x,-axis,axis),0.0);
    float d = length(v);
    float coverage = 1.0-smoothstep(radius-1.0,radius,d);
    half4 original = track.eval(p);
    if(coverage<=0.0) return original;
    // Magnify the track under the glass and gently bend light along the rim.
    float edge=clamp(d/max(radius,1.0),0.0,1.0);
    float2 normal=v/max(d,0.001);
    float2 samplePoint=center+local*(1.0-0.22*amount);
    samplePoint-=normal*rim*smoothstep(0.48,0.99,edge)*amount;
    half4 refracted=track.eval(samplePoint);
    return mix(original,refracted,half(coverage*amount));
}
"""
