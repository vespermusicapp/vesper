package `in`.nishantapps.vesper.ui.player.share

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.R

import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import `in`.nishantapps.vesper.playback.lyrics.TimedWord
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.ui.player.*
import `in`.nishantapps.vesper.ui.theme.*
import kotlin.math.*

internal enum class ClipMode(val labelRes:Int) { PLAYER(R.string.ui_minimal), LYRICS(R.string.ui_lyrics_only), BOTH(R.string.ui_hybrid) ;
    val label:String get()=appText(labelRes)
}
internal enum class ClipRatio(val labelRes:Int,val w:Int,val h:Int) {
    STORY(R.string.ui_9_16,720,1280), SQUARE(R.string.ui_1_1,720,720), LANDSCAPE(R.string.ui_16_9,1280,720)
;
    val label:String get()=appText(labelRes)
}
internal data class ClipCue(val ms:Long,val text:String,val words:List<TimedWord> = emptyList())
internal fun parseClipLrc(raw:String):List<ClipCue> {
    val stamp=Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    return raw.lineSequence().flatMap { line ->
        val matches=stamp.findAll(line).toList()
        val text=stamp.replace(line,"").trim().take(250)
        matches.asSequence().filter { text.isNotBlank() }.mapNotNull { m ->
            val sec=m.groupValues[2].toInt()
            if(sec>=60)null else ClipCue(m.groupValues[1].toLong()*60000+sec*1000+
                m.groupValues[3].padEnd(3,'0').toLong(),text)
        }
    }.take(5000).sortedBy { it.ms }.toList()
}
internal data class ClipStyle(val song:Record,val layout:PlayerLayout,val background:BackgroundPreferences,
    val motion:Boolean,val lyrics:LyricsAppearance,val mode:ClipMode,val ratio:ClipRatio,
    val startMs:Long,val durationMs:Long,val trackMs:Long,val cues:List<ClipCue>,val energy:List<Float> = emptyList())

/** Identical deterministic story-card canvas for preview and export. */
internal class ClipRender(private val config:ClipStyle,private val cover:Bitmap?,private val brand:Bitmap,preview:Boolean=false) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pigment=cover?.let { extractFluidPigment(it.asImageBitmap()) } ?: run {
        val colors=config.song.colors.map { it.toArgb() }.ifEmpty { listOf(0xff252126.toInt()) }.toIntArray()
        FluidPigment(colors,IntArray(144){colors[it*colors.size/144]})
    }
    private val accent=artworkAccent(pigment).toArgb()
    private var fluid=InkFluid().apply { change(pigment) }
    private var last=0L
    private val bg=Bitmap.createBitmap(80,144,Bitmap.Config.ARGB_8888)
    private val frame=Bitmap.createBitmap(config.ratio.w/(if(preview)2 else 1),config.ratio.h/(if(preview)2 else 1),Bitmap.Config.ARGB_8888)
    private val canvas=Canvas(frame)
    private val white=Color.WHITE
    private val muted=0xffbdbbc4.toInt()
    private fun fill(color:Int) { p.shader=null;p.style=Paint.Style.FILL;p.color=color }
    private fun text(t:String,x:Float,y:Float,size:Float,color:Int,bold:Boolean=false,center:Boolean=false,max:Float=400f) {
        fill(color);p.textSize=size;p.typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        p.textAlign=if(center)Paint.Align.CENTER else Paint.Align.LEFT
        val value=android.text.TextUtils.ellipsize(t,TextPaint(p),max,android.text.TextUtils.TruncateAt.END).toString()
        canvas.drawText(value,x,y,p)
    }
    private fun artwork(x:Float,y:Float,size:Float,circle:Boolean,rotation:Float=0f) {
        canvas.save()
        val rect=RectF(x,y,x+size,y+size)
        val clip=Path().apply { if(circle)addOval(rect,Path.Direction.CW) else addRoundRect(rect,14f,14f,Path.Direction.CW) }
        canvas.clipPath(clip);canvas.rotate(rotation,x+size/2,y+size/2)
        fill(accent);canvas.drawRect(rect,p)
        cover?.let { image ->
            val n=min(image.width,image.height);val l=(image.width-n)/2;val t=(image.height-n)/2
            canvas.drawBitmap(image,Rect(l,t,l+n,t+n),rect,p)
        }
        canvas.restore()
    }
    private fun block(value:String,left:Float,top:Float,width:Float,size:Float,color:Int,
                      lines:Int=2,bold:Boolean=true,alignment:Layout.Alignment=Layout.Alignment.ALIGN_NORMAL,
                      family:String="sans-serif"):Float {
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color=color;textSize=size;typeface=Typeface.create(family,if(bold)Typeface.BOLD else Typeface.NORMAL)
        }
        val layout=StaticLayout.Builder.obtain(value,0,value.length,paint,width.toInt().coerceAtLeast(1))
            .setAlignment(alignment).setIncludePad(false).setMaxLines(lines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        canvas.save();canvas.translate(left,top);layout.draw(canvas);canvas.restore()
        return layout.height.toFloat()
    }
    private val lyricAlignment=when(config.lyrics.alignment) {
        LyricAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
        LyricAlignment.AUTO -> if(config.mode==ClipMode.LYRICS)Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        LyricAlignment.END -> Layout.Alignment.ALIGN_OPPOSITE
        else -> Layout.Alignment.ALIGN_NORMAL
    }
    private val lyricHighlight=config.lyrics.highlight.color(
        androidx.compose.ui.graphics.Color.White,androidx.compose.ui.graphics.Color(accent)).toArgb()
    private val lyricSize=if(config.mode==ClipMode.LYRICS) (config.lyrics.size*1.12f).coerceIn(24f,40f) else (config.lyrics.size*.83f).coerceIn(17f,29f)
    private data class WordShape(val word:TimedWord,val path:Path)
    private data class LyricShape(val layout:StaticLayout,val paint:TextPaint,val words:List<WordShape>)
    private val lyricLayouts=object:LinkedHashMap<Int,LyricShape>(8,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Int,LyricShape>?)=size>6
    }
    private fun lyricShape(index:Int):LyricShape=lyricLayouts.getOrPut(index) {
        val cue=config.cues[index]
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize=lyricSize;typeface=Typeface.create(config.lyrics.font.androidFamily,Typeface.BOLD)
        }
        val layout=StaticLayout.Builder.obtain(cue.text,0,cue.text.length,paint,320)
            .setAlignment(lyricAlignment).setIncludePad(false).setMaxLines(if(config.mode==ClipMode.LYRICS)4 else 2)
            .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        val shapes=cue.words.filter{it.from>=0 && it.to>it.from && it.to<=cue.text.length &&
            it.startMs>=0 && it.endMs>=it.startMs}.map { word->
            WordShape(word,Path().apply{layout.getSelectionPath(word.from,word.to,this)})
        }
        LyricShape(layout,paint,shapes)
    }
    private fun fade(c:Int,alpha:Float)=Color.argb((Color.alpha(c)*alpha).roundToInt().coerceIn(0,255),Color.red(c),Color.green(c),Color.blue(c))
    private val completedWords=Path()
    private fun drawLyric(index:Int,y:Float,pos:Long,opacity:Float,active:Boolean):Float {
        val shape=lyricShape(index)
        canvas.save();canvas.translate(40f,y)
        // Use the same measured layout for dim and highlighted text. Selection
        // paths preserve shaping, wrapped lines, RTL runs and UTF-16 offsets.
        val timed=active && shape.words.isNotEmpty()
        shape.paint.color=fade(if(active)lyricHighlight else white,opacity*(if(timed).35f else 1f))
        shape.layout.draw(canvas)
        if(timed) {
            completedWords.reset()
            for(word in shape.words)if(word.word.progress(pos)>=1f)completedWords.addPath(word.path)
            if(!completedWords.isEmpty) {
                canvas.save();canvas.clipPath(completedWords)
                shape.paint.color=fade(lyricHighlight,opacity);shape.layout.draw(canvas);canvas.restore()
            }
            for(word in shape.words) {
                val progress=word.word.progress(pos)
                if(progress>0f && progress<1f) {
                    canvas.save();canvas.clipPath(word.path)
                    shape.paint.color=fade(lyricHighlight,opacity*progress)
                    shape.layout.draw(canvas);canvas.restore()
                }
            }
        }
        canvas.restore()
        return shape.layout.height.toFloat()
    }
    private fun storyLyrics(pos:Long,elapsed:Long,top:Float,bottom:Float) {
        val index=activeStoryCue(config.cues,pos)
        if(index<0 || bottom<=top)return
        val cue=config.cues[index]
        val next=config.cues.getOrNull(index+1)
        val opacity=storyLyricOpacity(elapsed,config.durationMs,pos,cue.ms,next?.ms,config.mode)
        if(opacity<=0f)return
        val previous=config.cues.getOrNull(index-1)
        val contiguous=previous!=null && cue.ms-previous.ms<=12_000
        val motion=storyLineMotion(pos,cue.ms)
        val distance=if(contiguous)lyricShape(index-1).layout.height+12f else 12f
        val y=top+distance*(1f-motion)
        canvas.save();canvas.clipRect(40f,top,360f,bottom)
        // A stable, eased vertical exchange instead of jumping between lines.
        if(contiguous && motion<1f) {
            drawLyric(index-1,y-distance,pos,(1f-motion)*.32f,false)
        }
        val h=drawLyric(index,y,pos,opacity,true)
        if(next!=null && y+h+12f+lyricSize<bottom)
            drawLyric(index+1,y+h+12f,pos,opacity*.30f,false)
        canvas.restore()
    }
    private fun storyCard(elapsed:Long) {
        val pos=config.startMs+elapsed
        // Match the shared-card proportions rather than recreating playback controls.
        val compact=config.mode==ClipMode.BOTH
        val size=if(compact) 250f else 320f
        val x=(400f-size)/2
        val y=if(compact)96f else 120f
        val left=40f
        fill(white)
        canvas.drawBitmap(brand,null,RectF(left-4f,61f,left+30f,95f),p)
        text("Vesper",left+32f,84f,15f,white,true,max=280f)
        fill(0x66000000);p.setShadowLayer(16f,0f,7f,0x66000000)
        canvas.drawRoundRect(x,y,x+size,y+size,14f,14f,p);p.clearShadowLayer()
        artwork(x,y,size,false)
        val titleY=y+size+22f
        val titleHeight=block(config.song.title,left,titleY,320f,if(compact)24f else 29f,white)
        val artistY=titleY+titleHeight+9f
        val artistHeight=block(config.song.artist,left,artistY,320f,15f,muted,1,false)
        if(compact)storyLyrics(pos,elapsed,artistY+artistHeight+26f,659f)
    }
    /** No cover or brand image in this mode; the cover only supplies background pigment. */
    private fun lyricsOnlyCard(elapsed:Long) {
        storyLyrics(config.startMs+elapsed,elapsed,230f,595f)
        block(config.song.title,40f,633f,320f,12f,0x88ffffff.toInt(),2,false,
            Layout.Alignment.ALIGN_CENTER)
    }

    fun render(elapsed:Long):Bitmap {
        val t=elapsed.coerceIn(0,config.durationMs)
        if(t<last){fluid=InkFluid().apply{change(pigment)};last=0}
        if(config.background.mode.fluid) {
            if(config.motion)while(last+25L<=t){
                val beat=config.energy.getOrElse((last/50).toInt()){0f}
                fluid.advance(.025f,beat);last+=25L
            }
            val colors=fluid.pixels()
            if(config.background.mode==BackgroundMode.DARK_LIQUID)for(i in colors.indices)colors[i]=darkLiquidColor(colors[i])
            bg.setPixels(colors,0,80,0,0,80,144)
            fill(white);canvas.drawBitmap(bg,null,RectF(0f,0f,frame.width.toFloat(),frame.height.toFloat()),p)
        } else {
            val colors=staticBackgroundColors(config.background,pigment).map{it.toArgb()}.toIntArray()
            fill(colors.firstOrNull()?:0xff252333.toInt())
            if(colors.size>1){
                val a=config.background.angle*PI/180;val dx=cos(a).toFloat();val dy=sin(a).toFloat()
                val w=frame.width.toFloat();val h=frame.height.toFloat();val e=(abs(dx)*w+abs(dy)*h)/2
                p.shader=LinearGradient(w/2-dx*e,h/2-dy*e,w/2+dx*e,h/2+dy*e,colors,null,Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f,0f,frame.width.toFloat(),frame.height.toFloat(),p);p.shader=null
        }
        fill(0x30000000)
        canvas.drawRect(0f,0f,frame.width.toFloat(),frame.height.toFloat(),p)
        fill(white)
        p.shader=LinearGradient(0f,0f,0f,frame.height.toFloat(),
            intArrayOf(0x10000000,0x18000000,0x99000000.toInt()),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,frame.width.toFloat(),frame.height.toFloat(),p);p.shader=null
        canvas.save()
        val scale=min(frame.width/400f,frame.height/700f)
        canvas.translate((frame.width-400*scale)/2,(frame.height-700*scale)/2);canvas.scale(scale,scale)
        when(config.mode) {
            ClipMode.LYRICS->lyricsOnlyCard(t)
            ClipMode.PLAYER,ClipMode.BOTH->storyCard(t)
        }
        canvas.restore()
        return frame
    }
}
