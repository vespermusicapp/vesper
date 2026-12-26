package `in`.nishantapps.vesper.ui.components
import `in`.nishantapps.vesper.ui.theme.LocalAppFont


import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Matte actions retain the existing API, but use a single quiet surface
 * rather than the layered glass used by navigation chrome. */
@Composable
internal fun GlassActionButton(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    content:@Composable RowScope.()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed && enabled)1f else 0f,
        tween(120),label="button press")
    val fill=lerp(Night,Ink,.105f+.075f*amount.coerceIn(0f,1f)).copy(alpha=.92f)
    Row(modifier.heightIn(min=44.dp).graphicsLayer {
        alpha=if(enabled)1f else .42f
        scaleX=1f-.015f*amount;scaleY=1f-.015f*amount
    }.adaptiveFocusOutline(14).clip(RoundedCornerShape(14.dp))
        .background(fill)
        .clickable(interactionSource=interaction,indication=null,enabled=enabled,role=Role.Button,onClick=onClick)
        .padding(horizontal=14.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.Center) {
        CompositionLocalProvider(LocalContentColor provides Ink,LocalTextStyle provides TextStyle(fontFamily=LocalAppFont.current,
            fontSize=14.sp,fontWeight=FontWeight.Medium)) { content() }
    }
}

/** Quiet text choices: only a selected/pressed item gets a flat color backing. */
@Composable
internal fun GlassChoiceChip(selected:Boolean,onClick:()->Unit,label:@Composable ()->Unit,
    modifier:Modifier=Modifier,leadingIcon:(@Composable ()->Unit)?=null) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,tween(120),label="choice press")
    val accent=Accent
    val selectedAmount by animateFloatAsState(if(selected)1f else 0f,tween(180),label="choice selection")
    val fill=lerp(Ink.copy(alpha=.055f*amount),accent.copy(alpha=.17f+.045f*amount),selectedAmount)
    Row(modifier.heightIn(min=42.dp).adaptiveFocusOutline(18).clip(RoundedCornerShape(18.dp))
        .background(fill)
        .selectable(selected=selected,interactionSource=interaction,indication=null,role=Role.RadioButton,onClick=onClick)
        .padding(horizontal=10.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides if(selected)accent else Muted,
            LocalTextStyle provides TextStyle(fontFamily=LocalAppFont.current,fontSize=13.sp,
                fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Medium)) {
            if(leadingIcon!=null){leadingIcon();Spacer(Modifier.width(6.dp))}
            label()
        }
    }
}

@Composable
internal fun GlassTextField(value:String,onValueChange:(String)->Unit,modifier:Modifier=Modifier,
    singleLine:Boolean=false,label:(@Composable ()->Unit)?=null,placeholder:(@Composable ()->Unit)?=null,
    leadingIcon:(@Composable ()->Unit)?=null,trailingIcon:(@Composable ()->Unit)?=null,
    minLines:Int=1,maxLines:Int=if(singleLine)1 else Int.MAX_VALUE,
    keyboardOptions:KeyboardOptions=KeyboardOptions.Default,isError:Boolean=false,
    visualTransformation:VisualTransformation=VisualTransformation.None) {
    val color=if(isError)Color(0xffffaaa8) else Ink
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(label!=null)CompositionLocalProvider(LocalContentColor provides Muted,
            LocalTextStyle provides TextStyle(fontFamily=LocalAppFont.current,fontSize=12.sp)){label()}
        BasicTextField(value,onValueChange,Modifier.fillMaxWidth().glass(18,if(isError)1.4f else .85f),
            singleLine=singleLine,minLines=minLines,maxLines=maxLines,keyboardOptions=keyboardOptions,
            visualTransformation=visualTransformation,
            textStyle=TextStyle(fontFamily=LocalAppFont.current,color=color,fontSize=15.sp),cursorBrush=SolidColor(Accent),
            decorationBox={field->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=13.dp,vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalContentColor provides Muted,LocalTextStyle provides TextStyle(fontFamily=LocalAppFont.current,fontSize=14.sp)) {
                        if(leadingIcon!=null){leadingIcon();Spacer(Modifier.width(9.dp))}
                        Box(Modifier.weight(1f)) {
                            if(value.isEmpty() && placeholder!=null)placeholder()
                            field()
                        }
                        if(trailingIcon!=null)trailingIcon()
                    }
                }
            })
    }
}

@Composable
internal fun GlassSlider(value:Float,onValueChange:(Float)->Unit,modifier:Modifier=Modifier,
    valueRange:ClosedFloatingPointRange<Float> =0f..1f,steps:Int=0,tint:Color=Accent,description:String="Adjustment",fillOrigin:Float?=null) {
    LiquidGlassSeekBar(value,onValueChange,{},true,modifier,
        valueRange=valueRange,steps=steps,tint=tint,description=description,fillOrigin=fillOrigin)
}
