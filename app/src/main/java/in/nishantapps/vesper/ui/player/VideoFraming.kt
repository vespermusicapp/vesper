package `in`.nishantapps.vesper.ui.player

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Zoom is relative to fitting the complete frame. Pan is measured in viewport fractions. */
internal data class VideoFraming(val zoom:Float=1f,val panX:Float=0f,val panY:Float=0f)
internal data class VideoViewport(val width:Float,val height:Float,val fitWidth:Float,val fitHeight:Float) {
    val fillZoom:Float get()=max(width/fitWidth,height/fitHeight).coerceAtLeast(1f)
    val maxZoom:Float get()=max(3f,fillZoom*1.35f)
    fun clamp(request:VideoFraming):VideoFraming {
        val zoom=request.zoom.takeIf{it.isFinite()}?.coerceIn(1f,maxZoom) ?: 1f
        val x=((fitWidth*zoom-width)/2f).coerceAtLeast(0f)/width
        val y=((fitHeight*zoom-height)/2f).coerceAtLeast(0f)/height
        return VideoFraming(zoom,request.panX.takeIf{it.isFinite()}?.coerceIn(-x,x) ?: 0f,
            request.panY.takeIf{it.isFinite()}?.coerceIn(-y,y) ?: 0f)
    }
    fun hasGap(frame:VideoFraming):Boolean=fitWidth*frame.zoom<width-1f || fitHeight*frame.zoom<height-1f
    fun gesture(before:VideoFraming,zoomChange:Float,centroidX:Float,centroidY:Float,panX:Float,panY:Float):VideoFraming {
        val current=clamp(before)
        val next=clamp(VideoFraming(current.zoom*zoomChange,current.panX,current.panY))
        val scale=next.zoom/current.zoom
        // Keep the point under the fingers anchored while scaling, and then translate with them.
        return clamp(VideoFraming(next.zoom,
            ((centroidX-width/2f)*(1f-scale)+current.panX*width*scale+panX)/width,
            ((centroidY-height/2f)*(1f-scale)+current.panY*height*scale+panY)/height))
    }
    fun fitOrFill(frame:VideoFraming):VideoFraming=if(frame.zoom>1.02f)VideoFraming() else VideoFraming(fillZoom)
    fun label(frame:VideoFraming):String=when {
        frame.zoom<=1.02f -> "Fit"
        abs(frame.zoom-fillZoom)<.025f -> "Fill"
        else -> "${(frame.zoom*100f+.5f).toInt()}%"
    }
}
internal fun videoViewport(aspect:Float,width:Float,height:Float):VideoViewport {
    val w=width.takeIf{it.isFinite() && it>0f} ?: 1f
    val h=height.takeIf{it.isFinite() && it>0f} ?: 1f
    val a=aspect.takeIf{it.isFinite() && it>0f} ?: (w/h)
    val fitW=min(w,h*a)
    return VideoViewport(w,h,fitW,fitW/a)
}

/** Four small, live edge samples, held only in memory. No full-frame copy or extra video decoder. */
internal data class VideoAmbientColors(val topLeft:Int,val topRight:Int,val bottomLeft:Int,val bottomRight:Int)
internal fun videoAmbientColors(pixels:IntArray,width:Int,height:Int):VideoAmbientColors? {
    if(width<2 || height<2 || pixels.size<width*height)return null
    fun average(x0:Int,x1:Int,y0:Int,y1:Int):Int? {
        var r=0L;var g=0L;var b=0L;var n=0
        for(y in y0 until y1)for(x in x0 until x1) {
            val p=pixels[y*width+x]
            if(p ushr 24==0)continue
            r+=(p ushr 16 and 255);g+=(p ushr 8 and 255);b+=(p and 255);n++
        }
        if(n==0)return null
        return (0xff shl 24) or ((r/n).toInt() shl 16) or ((g/n).toInt() shl 8) or (b/n).toInt()
    }
    return VideoAmbientColors(average(0,width/2,0,height/2) ?: return null,
        average(width/2,width,0,height/2) ?: return null,
        average(0,width/2,height/2,height) ?: return null,
        average(width/2,width,height/2,height) ?: return null)
}
