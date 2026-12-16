package `in`.nishantapps.vesper.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.localization.uiText

/** Flat secondary controls; only the main transport action needs a prominent lens. */
@Composable
internal fun PlayerAction(icon:ImageVector,label:String,modifier:Modifier=Modifier,
    selected:Boolean=false,size:Int=48,glyph:Int=25,onClick:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed).88f else 1f,
        spring(dampingRatio=.78f,stiffness=500f),label="player action scale")
    val tint by animateColorAsState(if(selected)Accent else Ink,tween(220),label="player action tint")
    val description=uiText(label)
    Box(modifier.size(size.dp).adaptiveFocusOutline(size/2).clip(RoundedCornerShape((size/2).dp))
        .background(Ink.copy(alpha=if(pressed).08f else 0f))
        .semantics{this.selected=selected;contentDescription=description}
        .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=onClick),
        contentAlignment=Alignment.Center) {
        Box(Modifier.size(glyph.dp).graphicsLayer{scaleX=scale;scaleY=scale},contentAlignment=Alignment.Center) {
            Crossfade(icon,animationSpec=tween(160),label="player action glyph") { glyphIcon ->
                Icon(glyphIcon,null,Modifier.fillMaxSize(),tint=tint)
            }
        }
    }
}

@Composable
internal fun PlayerViewTab(icon:ImageVector,label:String,active:Boolean,modifier:Modifier=Modifier,
    onClick:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val fill by animateFloatAsState(if(active)1f else if(pressed).45f else 0f,
        tween(220,easing=FastOutSlowInEasing),label="player tab highlight")
    val tint by animateColorAsState(if(active)Ink else Muted,tween(220),label="player tab tint")
    val description=uiText(label)
    Box(modifier.heightIn(min=48.dp).adaptiveFocusOutline(24)
        .semantics{selected=active;contentDescription=description}
        .clip(RoundedCornerShape(24.dp))
        .clickable(interactionSource=interaction,indication=null,role=Role.Tab,onClick=onClick),
        contentAlignment=Alignment.Center) {
        Row(Modifier.clip(RoundedCornerShape(22.dp))
            .background(Ink.copy(alpha=.075f*fill))
            .padding(horizontal=12.dp,vertical=10.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Icon(icon,null,Modifier.size(23.dp),tint=tint)
            AnimatedVisibility(active,enter=expandHorizontally(tween(220))+fadeIn(tween(180)),
                exit=shrinkHorizontally(tween(180))+fadeOut(tween(120))) {
                Text(description,Modifier.padding(start=6.dp).clearAndSetSemantics{},
                    color=tint,fontSize=11.sp,fontWeight=FontWeight.Medium,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}
