package `in`.nishantapps.vesper.ui.player

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.view.TextureView
import android.graphics.Matrix
import android.graphics.Bitmap
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import kotlin.math.max
import `in`.nishantapps.vesper.playback.video.MusicVideoPhase
import `in`.nishantapps.vesper.playback.video.MusicVideoSession
import `in`.nishantapps.vesper.ui.components.Accent
import `in`.nishantapps.vesper.ui.components.RecordIcons
import `in`.nishantapps.vesper.ui.localization.uiText

/** Center-crop in texture coordinates, keeping the source aspect while covering the viewport. */
internal fun videoCropScale(aspect:Float,width:Int,height:Int):Pair<Float,Float> {
    if(!aspect.isFinite() || aspect<=0f || width<=0 || height<=0)return 1f to 1f
    val viewport=width.toFloat()/height
    return max(1f,aspect/viewport) to max(1f,viewport/aspect)
}

private fun TextureView.applyVideoCrop(aspect:Float,fill:Boolean) {
    val (sx,sy)=if(fill)videoCropScale(aspect,width,height) else 1f to 1f
    setTransform(Matrix().apply { setScale(sx,sy,width*.5f,height*.5f) })
}

/** A texture, unlike a surface view, follows the player's rounded corners, swipes and lyric transition. */
@OptIn(UnstableApi::class)
@Composable
internal fun MusicVideoSurface(video:MusicVideoSession,playing:Boolean,active:Boolean,corner:Dp,modifier:Modifier=Modifier,
    cropToFill:Boolean=false,sampleAmbient:Boolean=false,retainVisual:Boolean=false,onAmbient:(VideoAmbientColors)->Unit={}) {
    val context=LocalContext.current
    val view=remember(context){TextureView(context)}
    val player=if(retainVisual)video.visualPlayer else video.player
    val description=stringResource(R.string.ui_music_video)
    val aspect=video.aspectRatio
    // A viewport-sized TextureView stays cheap even for extremely tall or wide videos.
    // Transform its content, not its measured size; no oversized offscreen buffers.
    DisposableEffect(view,aspect,cropToFill) {
        val layout=View.OnLayoutChangeListener { _,_,_,_,_,_,_,_,_->view.applyVideoCrop(aspect,cropToFill) }
        view.addOnLayoutChangeListener(layout)
        view.applyVideoCrop(aspect,cropToFill)
        onDispose {view.removeOnLayoutChangeListener(layout)}
    }
    val reportAmbient by rememberUpdatedState(onAmbient)
    // The fitted texture is sampled at a tiny size only when the stage has gaps.
    // Keep one reusable bitmap; never save a frame or submit it to another decoder.
    LaunchedEffect(view,player,active,sampleAmbient,playing) {
        if(!active || !sampleAmbient || player==null)return@LaunchedEffect
        val bitmap=Bitmap.createBitmap(16,10,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(160)
        try {
            while(isActive) {
                if(view.isAvailable) {
                    runCatching {
                        if(view.getBitmap(bitmap)!=null) {
                            bitmap.getPixels(pixels,0,16,0,0,16,10)
                            videoAmbientColors(pixels,16,10)?.let(reportAmbient)
                        }
                    }
                }
                delay(if(playing)300L else 950L)
            }
        } finally { bitmap.recycle() }
    }
    // During a transition two player screens can exist; only the active one owns the picture.
    DisposableEffect(player,view,active) {
        if(active)player?.setVideoTextureView(view)
        onDispose { player?.clearVideoTextureView(view) }
    }
    Box(modifier.then(if(corner>0.dp)Modifier.clip(RoundedCornerShape(corner)) else Modifier)
        .background(Color.Black).semantics{contentDescription=description}) {
        AndroidView({view},Modifier.fillMaxSize()) { it.keepScreenOn=playing && active }
    }
}

@Composable
internal fun MusicVideoButton(phase:MusicVideoPhase,modeSelected:Boolean,size:Int,onClick:()->Unit) {
    if(phase!=MusicVideoPhase.LOADING) {
        PlayerAction(RecordIcons.Video,if(modeSelected)stringResource(R.string.ui_back_to_audio) else stringResource(R.string.ui_play_music_video),selected=modeSelected,size=size,onClick=onClick)
        return
    }
    val description=stringResource(R.string.ui_finding_music_video)
    Box(Modifier.size(size.dp).clip(CircleShape).semantics{contentDescription=description}
        .clickable(role=Role.Button,onClick=onClick),contentAlignment=Alignment.Center) {
        CircularProgressIndicator(Modifier.size(22.dp),color=Accent,strokeWidth=2.dp)
    }
}
