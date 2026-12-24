package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.isRemoteTrack

import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.playback.lyrics.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Do not guess lyric timings. These are provider-supplied timed captions. */
internal fun orderedPlaybackCues(cues: List<YouTubeTranscriptCue>): List<YouTubeTranscriptCue> =
    cues.filter { it.startOffsetMs >= 0 && it.text.isNotBlank() }
        .sortedBy { it.startOffsetMs }.distinctBy { it.startOffsetMs to it.text }

internal fun activePlaybackCue(cues: List<YouTubeTranscriptCue>,position: Long): Int {
    var low=0; var high=cues.lastIndex; var found=-1
    while(low<=high) {
        val middle=(low+high) ushr 1
        if(cues[middle].startOffsetMs<=position) { found=middle; low=middle+1 }
        else high=middle-1
    }
    return found
}

/** A lyric stays active for its entire provider-supplied line interval,
 * including pauses between timed words. Gaps between lines remain inactive. */
internal fun activeSungCue(cues:List<YouTubeTranscriptCue>,position:Long):Int {
    val index=activePlaybackCue(cues,position)
    val cue=cues.getOrNull(index) ?: return -1
    if(isInstrumentalLyric(cue.text) || cue.durationMs<=0 ||
        position-cue.startOffsetMs>=cue.durationMs)return -1
    return index
}

@Composable
internal fun PlayerLyrics(m:RoomModel, modifier:Modifier=Modifier,visible:Boolean=true,focused:Boolean=false,immersive:Boolean=false,
    videoCaption:Boolean=false,compactVideo:Boolean=false,centeredVideoOverlay:Boolean=false,onExpand:()->Unit={}) {
    val record=m.currentRecord ?: return
    val track=record.tracks.getOrNull(m.trackIndex) ?: return
    val document=m.playerLyricDocument(track.id)
    val original=document.rich
    val originalCues=document.cues
    val videoMode=m.musicVideo.isOpen && m.musicVideo.trackId==track.id
    val alignment=m.musicVideo.alignment.takeIf{videoMode}
    val audioDuration=m.lyricAudioDuration()
    val videoDuration=m.duration.takeIf{videoMode} ?: 0L
    // Build a video-native TTML/LRC-equivalent document once per change of alignment, not per frame.
    val videoLyrics=remember(original,originalCues,alignment,audioDuration,videoDuration) {
        alignment?.let{retimeVideoLyrics(original,originalCues,it,audioDuration,videoDuration)}
    }
    val rich=if(videoMode)videoLyrics?.rich else original
    val cues=if(videoMode)videoLyrics?.cues.orEmpty() else originalCues
    val videoUnaligned=videoMode && originalCues.isNotEmpty() && cues.isEmpty()
    val timed=cues.isNotEmpty()
    val text=remember(document){document.untimedText}
    val clock=remember(track.id) { mutableLongStateOf(m.lyricClock(track.id)) }
    LaunchedEffect(track.id,visible,timed,m.playing,m.buffering,rich?.hasWordTiming,videoMode) {
        if(visible && timed && m.playing && !m.buffering) {
            while(true) {
                withFrameNanos { }
                clock.longValue=m.lyricClock(track.id)
            }
        } else clock.longValue=m.lyricClock(track.id)
    }
    LaunchedEffect(m.position,visible,videoMode,alignment) {
        if(visible)clock.longValue=m.lyricClock(track.id)
    }
    val appearance=if(compactVideo)m.lyricsAppearance.copy(size=(m.lyricsAppearance.size*.80f).toInt().coerceAtLeast(18))
        else m.lyricsAppearance
    // The video ticker never substitutes another lyric document or shows a stale line in an instrumental gap.
    if(videoCaption) {
        if(timed)CurrentLyricViewport(cues,rich,clock,modifier,appearance)
        else if(videoUnaligned && m.musicVideo.aligning)Box(modifier,contentAlignment=Alignment.Center) {
            Text(stringResource(R.string.ui_synchronizing_video_lyrics),color=Muted,fontSize=12.sp,textAlign=TextAlign.Center)
        }
        return
    }
    var offlineConfirm by remember(track.id){mutableStateOf(false)}
    if(offlineConfirm)AlertDialog(onDismissRequest={offlineConfirm=false},title={Text(stringResource(R.string.ui_keep_lyrics_offline))},
        text={Text(stringResource(R.string.ui_save_a_private_copy_on_this_device_only_if_you_have_permission))},
        confirmButton={TextButton(onClick={m.keepLyricsOffline(track.id);offlineConfirm=false}){Text(stringResource(R.string.ui_save_offline))}},
        dismissButton={TextButton(onClick={offlineConfirm=false}){Text(stringResource(R.string.ui_cancel))}})
    val offlineControls:@Composable ()->Unit={
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassActionButton(onClick={offlineConfirm=true},modifier=Modifier.weight(1f)){Text(stringResource(R.string.ui_keep_offline))}
            GlassActionButton(onClick={m.removeOfflineLyrics(track.id)},modifier=Modifier.weight(1f)){Text(stringResource(R.string.ui_remove_copy))}
        }
    }
    val context=LocalContext.current
    val shareSelection:(List<YouTubeTranscriptCue>,Boolean)->Unit={ chosen,includeText ->
        val start=chosen.firstOrNull()?.startOffsetMs ?: 0L
        val videoId=m.musicVideo.videoId?.takeIf{videoMode && it.matches(Regex("[A-Za-z0-9_-]{11}"))}
        val link=if(videoId!=null)"https://www.youtube.com/watch?v=$videoId&t=${start/1000}s"
            else track.id.removePrefix("yt-track-").takeIf{!videoMode && track.isRemoteTrack && it.matches(Regex("[A-Za-z0-9_-]{11}"))}
                ?.let{"https://music.youtube.com/watch?v=$it&t=${start/1000}s"}
        val payload=buildString {
            append(track.title);append(" · ");append(track.artist ?: record.artist)
            if(includeText && chosen.isNotEmpty()){append("\n\n");append(chosen.joinToString("\n"){it.text})}
            if(link!=null){append("\n\n");append(link)}
            else {append("\n");append("%d:%02d".format(start/60000,(start/1000)%60))}
        }
        runCatching{context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,payload),appText(R.string.ui_share_lyrics)))}
    }
    val loading=m.lyricsLoadingFor(track.id) || m.captionsLoadingFor(track.id) ||
        m.syncedLoadingFor(track.id) || m.wordLyricsLoadingFor(track.id)
    val fontSize=appearance.size
    Box(modifier) {
        key(track.id,timed,videoMode) {
            when {
                timed && immersive -> ImmersiveLyricViewport(cues,rich,clock,focused,Modifier.fillMaxSize(),appearance,shareSelection,offlineControls) { cue ->
                    m.seekLyricTime(cue.startOffsetMs)
                }
                timed -> if(focused) {
                    CurrentLyricViewport(cues,rich,clock,Modifier.fillMaxSize(),appearance)
                } else TimedLyricViewport(cues,clock,Modifier.fillMaxSize(),appearance,rich,centeredVideoOverlay=centeredVideoOverlay,
                    onShare=shareSelection,offlineControls=offlineControls) { cue ->
                    m.seekLyricTime(cue.startOffsetMs)
                }
                focused && text.isNotBlank() -> Column(Modifier.align(Alignment.Center).padding(16.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text(if(videoUnaligned && m.musicVideo.aligning)stringResource(R.string.ui_synchronizing_video_lyrics) else stringResource(R.string.ui_lyrics_are_not_synchronized),color=Ink,fontSize=22.sp,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold)
                    Text(stringResource(R.string.ui_open_full_lyrics_to_read_along),color=Muted,fontSize=13.sp,textAlign=TextAlign.Center)
                    GlassActionButton(onClick=onExpand){Text(stringResource(R.string.ui_view_lyrics))}
                }
                text.isNotBlank() -> {
                    val lines=remember(text) { text.lineSequence().map(String::trim).filter(String::isNotBlank).toList() }
                    LazyColumn(Modifier.fillMaxSize().lyricEdges(),contentPadding=PaddingValues(top=20.dp,bottom=36.dp),
                        verticalArrangement=Arrangement.spacedBy(19.dp)) {
                        if(videoUnaligned && originalCues.isNotEmpty())item {
                            Text(if(m.musicVideo.aligning)stringResource(R.string.ui_synchronizing_video_lyrics) else stringResource(R.string.ui_video_timing_could_not_be_verified),
                                color=Muted,fontSize=13.sp,modifier=Modifier.fillMaxWidth(),textAlign=TextAlign.Center)
                        }
                        itemsIndexed(lines) { _,line ->
                            Text(line,color=Ink.copy(alpha=.88f),fontSize=fontSize.sp,lineHeight=(fontSize+6).sp,
                                fontWeight=FontWeight.Bold,fontFamily=appearance.font.family,
                                textAlign=appearance.alignment.resolve(false),modifier=Modifier.fillMaxWidth())
                        }
                    }
                }
                else -> Column(Modifier.align(Alignment.Center).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(loading) {
                        CircularProgressIndicator(Modifier.size(28.dp),color=Ink,strokeWidth=2.dp)
                        Text(stringResource(R.string.ui_loading_lyrics),color=Muted)
                    } else {
                        if(!focused)Icon(RecordIcons.Lyrics,null,Modifier.size(38.dp),tint=Muted)
                        Text(stringResource(R.string.ui_lyrics_unavailable),color=Ink,fontWeight=FontWeight.Medium)
                        GlassActionButton(onClick={
                            m.loadWordLyrics(force=true)
                            if(track.isRemoteTrack) { m.loadRemotePlaybackContext(force=true);m.loadTranscript(force=true) }
                            else m.loadSyncedLyrics(force=true)
                        }) { Text(stringResource(R.string.ui_try_again)) }
                    }
                }
            }
        }
    }
}

/**
 * The active lyric shares bounds between the two presentations. Surrounding
 * rows fade independently, while both presentations read the same live clock.
 * The list is initially positioned at the playing line, not at the song start.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ImmersiveLyricViewport(cues:List<YouTubeTranscriptCue>,rich:RichLyrics?,
    position:State<Long>,focused:Boolean,modifier:Modifier,appearance:LyricsAppearance,onShare:(List<YouTubeTranscriptCue>,Boolean)->Unit,offlineControls:@Composable ()->Unit,onSeek:(YouTubeTranscriptCue)->Unit) {
    SharedTransitionLayout(modifier.clipToBounds()) {
        AnimatedContent(targetState=focused,modifier=Modifier.fillMaxSize(),
            transitionSpec={
                (fadeIn(tween(360,delayMillis=80)) togetherWith fadeOut(tween(240)))
            },label="immersive lyrics expansion") { single ->
            val visibility=this@AnimatedContent
            val sharedRow:@Composable (Int)->Modifier={index ->
                val cue=cues[index]
                Modifier.sharedBounds(
                    sharedContentState=rememberSharedContentState("lyric-${cue.startOffsetMs}-$index"),
                    animatedVisibilityScope=visibility,
                    boundsTransform={_,_->tween(460,easing=FastOutSlowInEasing)},
                    resizeMode=SharedTransitionScope.ResizeMode.ScaleToBounds(),
                    enter=fadeIn(tween(320,delayMillis=90)),
                    exit=fadeOut(tween(250)))
            }
            if(single)CurrentLyricViewport(cues,rich,position,Modifier.fillMaxSize(),appearance,sharedRow)
            else TimedLyricViewport(cues,position,Modifier.fillMaxSize(),appearance,rich,
                initiallyAnchored=true,sharedRow=sharedRow,onShare=onShare,offlineControls=offlineControls,onSeek=onSeek)
        }
    }
}

/** Focus view shows only a real currently active provider cue. No fabricated
 * timings for plain lyrics, and no held line during a known instrumental gap. */
@Composable
private fun CurrentLyricViewport(cues:List<YouTubeTranscriptCue>,rich:RichLyrics?,
    position:State<Long>,modifier:Modifier,appearance:LyricsAppearance,sharedRow:@Composable (Int)->Modifier={Modifier}) {
    val active by remember(cues,position) { derivedStateOf { activeSungCue(cues,position.value) } }
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center) {
        val fontSize=appearance.focusedSize(maxHeight<180.dp)
        val alignment=appearance.alignment.resolve(true)
        val highlight=appearance.highlight.color(Ink,Accent)
        AnimatedContent(targetState=active,modifier=Modifier.fillMaxWidth(),
            transitionSpec={fadeIn(tween(220)) togetherWith fadeOut(tween(110))},
            contentAlignment=Alignment.Center,label="current lyric") { index ->
            val cue=cues.getOrNull(index)
            // Leave the focused viewport empty during introductions and instrumental gaps.
            if(cue!=null) {
                val line=rich?.lines?.getOrNull(index)
                Column(Modifier.fillMaxWidth().then(sharedRow(index)).heightIn(max=maxHeight).verticalScroll(rememberScrollState()).padding(vertical=8.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    if(line!=null && line.words.isNotEmpty()) {
                        KaraokeLine(line,position,fontSize,appearance,alignment,focused=true)
                    } else Text(cue.text,color=highlight,fontSize=fontSize.sp,lineHeight=(fontSize+9).sp,
                        fontWeight=FontWeight.Bold,fontFamily=appearance.font.family,textAlign=alignment,modifier=Modifier.fillMaxWidth())
                    if(line!=null)AdditionalLyrics(line,position,appearance,alignment,true,true)
                }
            }
        }
    }
}

/** Lazy list item offsets and viewportStart are in the same coordinate system.
 * Account for content padding and the measured line height, not just the item top. */
internal fun videoLyricCenterDelta(itemOffset:Int,itemHeight:Int,viewportStart:Int,viewportEnd:Int):Float {
    val height=(viewportEnd-viewportStart).coerceAtLeast(0)
    if(height<=0)return 0f
    val target=if(itemHeight>=height)viewportStart.toFloat()
        else viewportStart+height*.48f-itemHeight*.5f
    return itemOffset-target
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun TimedLyricViewport(cues:List<YouTubeTranscriptCue>,position:State<Long>,modifier:Modifier,appearance:LyricsAppearance,
    rich:RichLyrics?,initiallyAnchored:Boolean=false,sharedRow:@Composable (Int)->Modifier={Modifier},
    centeredVideoOverlay:Boolean=false,onShare:(List<YouTubeTranscriptCue>,Boolean)->Unit, offlineControls:@Composable ()->Unit, onSeek:(YouTubeTranscriptCue)->Unit) {
    val fontSize=appearance.size
    val alignment=appearance.alignment.resolve(false)
    val highlight=appearance.highlight.color(Ink,Accent)
    var following by remember { mutableStateOf(true) }
    var selection by remember(cues){mutableStateOf<Set<Int>>(emptySet())}
    var shareConfirm by remember{mutableStateOf(false)}
    fun toggle(index:Int){following=false;selection=if(index in selection)selection-index else selection+index}
    if(shareConfirm)AlertDialog(onDismissRequest={shareConfirm=false},title={Text(stringResource(R.string.ui_share_selected_lyrics))},
        text={Text(stringResource(R.string.ui_share_a_timestamp_link_or_include_the_selected_text_only_if_yo))},
        confirmButton={TextButton(onClick={onShare(selection.sorted().mapNotNull(cues::getOrNull),true);shareConfirm=false;selection=emptySet()}){Text(stringResource(R.string.ui_i_have_permission))}},
        dismissButton={TextButton(onClick={onShare(selection.sorted().mapNotNull(cues::getOrNull),false);shareConfirm=false;selection=emptySet()}){Text(stringResource(R.string.ui_share_link_only))}})

    val anchor by remember(cues,position) { derivedStateOf { activePlaybackCue(cues,position.value) } }
    val active by remember(cues,position) { derivedStateOf { activeSungCue(cues,position.value) } }
    val gesture=remember {
        object:NestedScrollConnection {
            override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset {
                if(source==NestedScrollSource.UserInput && available.y!=0f) following=false
                return Offset.Zero
            }
        }
    }
    BoxWithConstraints(modifier) {
        val topOffset=with(LocalDensity.current){(maxHeight*.19f).roundToPx()}
        val initialIndex=anchor.coerceIn(0,cues.lastIndex.coerceAtLeast(0))
        val state=rememberLazyListState(
            initialFirstVisibleItemIndex=initialIndex,
            initialFirstVisibleItemScrollOffset=0)
        var firstFollow by remember { mutableStateOf(true) }
        LaunchedEffect(anchor,following,topOffset,cues,centeredVideoOverlay) {
            if(following) {
                if(centeredVideoOverlay) {
                    var item=state.layoutInfo.visibleItemsInfo.firstOrNull{it.index==initialIndex}
                    if(firstFollow || item==null) {
                        if(firstFollow)state.scrollToItem(initialIndex)
                        else state.animateScrollToItem(initialIndex)
                        item=state.layoutInfo.visibleItemsInfo.firstOrNull{it.index==initialIndex}
                    }
                    if(item!=null) {
                        val info=state.layoutInfo
                        val delta=videoLyricCenterDelta(item.offset,item.size,info.viewportStartOffset,info.viewportEndOffset)
                        if(kotlin.math.abs(delta)>1f) {
                            if(firstFollow)state.scrollBy(delta)
                            else state.animateScrollBy(delta,tween(460,easing=FastOutSlowInEasing))
                        }
                    }
                    firstFollow=false
                } else if(firstFollow) {
                    firstFollow=false
                    state.scrollToItem(initialIndex,-topOffset)
                } else {
                    val item=state.layoutInfo.visibleItemsInfo.firstOrNull{it.index==initialIndex}
                    if(item!=null)state.animateScrollBy((item.offset-topOffset).toFloat(),tween(420,easing=FastOutSlowInEasing))
                    else state.animateScrollToItem(initialIndex,-topOffset)
                }
            }
        }
        // A brief manual browse should not leave the video lyric ticker permanently behind.
        LaunchedEffect(centeredVideoOverlay,following,state.isScrollInProgress,selection) {
            if(centeredVideoOverlay && !following && !state.isScrollInProgress && selection.isEmpty()) {
                kotlinx.coroutines.delay(3500)
                following=true
            }
        }
        LazyColumn(Modifier.fillMaxSize().lyricEdges().nestedScroll(gesture),state=state,
            contentPadding=if(centeredVideoOverlay)PaddingValues(top=maxHeight*.48f,bottom=maxHeight*.56f)
                else PaddingValues(top=20.dp,bottom=maxHeight*.65f),
            verticalArrangement=Arrangement.spacedBy(if(centeredVideoOverlay)13.dp else 21.dp)) {
            itemsIndexed(cues,key={i,cue->"${cue.startOffsetMs}-$i"}) { i,cue ->
                val selected=i==active
                val mutedColor=Ink.copy(alpha=if(centeredVideoOverlay) {
                    when(kotlin.math.abs(i-anchor)) {0->.42f;1->if(i<anchor).27f else .38f;else->.18f}
                } else if(i<anchor).30f else .42f)
                // Manual browsing only pauses automatic scrolling. The playback clock
                // remains the sole source of emphasis, including during a user's drag.
                val animatedColor by animateColorAsState(if(selected)highlight else mutedColor,
                    tween(340),label="lyric emphasis")
                // Clear immediately when no vocal interval is active.
                val color=if(i in selection)highlight else if(active<0)mutedColor else animatedColor
                val distance=kotlin.math.abs(i-anchor)
                val softness=appearance.blur*if(centeredVideoOverlay && distance>1)1.7f else 1f
                val blur by animateDpAsState(if(selected || selection.isNotEmpty())0.dp else softness.dp,tween(340),label="lyric focus")
                val line=rich?.lines?.getOrNull(i)
                Column(Modifier.fillMaxWidth().then(sharedRow(i)).clip(RoundedCornerShape(12.dp))
                    .background(if(i in selection)Ink.copy(alpha=.12f) else Color.Transparent)
                    .combinedClickable(onClick={if(selection.isNotEmpty())toggle(i) else {onSeek(cue);following=true}},
                        onLongClick={toggle(i)},onLongClickLabel="Select lyric for sharing").blur(blur)) {
                    if(i==active && line!=null && line.words.isNotEmpty()) {
                        KaraokeLine(line,position,fontSize,appearance,alignment)
                    } else Text(cue.text,color=color,fontSize=fontSize.sp,lineHeight=(fontSize+6).sp,
                        fontWeight=FontWeight.Bold,fontFamily=appearance.font.family,textAlign=alignment,
                        modifier=Modifier.fillMaxWidth())
                    if(line!=null)AdditionalLyrics(line,position,appearance,alignment,selected,false)

                }
            }
            if(rich!=null) item("lyrics-credit") {
                val uri=LocalUriHandler.current
                Column(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
                    if(rich.provider==LyricsSource.UNISON) {
                        Text(stringResource(R.string.ui_lyrics_from_unison),color=Muted,fontSize=12.sp,
                            modifier=Modifier.clickable { uri.openUri("https://unison.betterlyrics.org/song/"+rich.videoId) })
                        Text(stringResource(R.string.ui_submitted_by)+rich.contributor,color=Muted,fontSize=12.sp,
                            modifier=Modifier.clickable { uri.openUri("https://unison.betterlyrics.org/curator/"+rich.contributorId) })
                    } else Text(stringResource(R.string.ui_lyrics_from)+rich.provider.label+(rich.upstream?.let { " · "+it } ?: ""),color=Muted,fontSize=12.sp)
                    Spacer(Modifier.height(12.dp));offlineControls()
                }
            }
        }
        AnimatedVisibility(selection.isNotEmpty(),Modifier.align(Alignment.BottomCenter).padding(bottom=8.dp),enter=fadeIn(),exit=fadeOut()) {
            Row(Modifier.glass(22).padding(6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                GlassActionButton(onClick={selection=emptySet();following=true}){Text(stringResource(R.string.ui_cancel))}
                GlassActionButton(onClick={shareConfirm=true}){Text(stringResource(R.string.ui_share_value , (selection.size).toString()))}
            }
        }
        AnimatedVisibility(!following && selection.isEmpty(),Modifier.align(Alignment.BottomCenter).padding(bottom=8.dp),enter=fadeIn(),exit=fadeOut()) {
            GlassActionButton(onClick={following=true}) { Text(stringResource(R.string.ui_resume_following),color=Ink) }
        }
    }
}

/** The actual text layout supplies glyph bounds, so wrapping and RTL runs keep their shape.
 *  Only the active row reads the frame clock in its draw phase.
 */
@Composable
private fun KaraokeLine(line:WordLyricLine,position:State<Long>,fontSize:Int,appearance:LyricsAppearance,
    textAlign:TextAlign=TextAlign.Start,focused:Boolean=false) {
    var layout by remember(line.cue.text,fontSize,appearance.font,textAlign) { mutableStateOf<TextLayoutResult?>(null) }
    val lit=appearance.highlight.color(Ink,Accent)
    Text(line.cue.text,modifier=Modifier.fillMaxWidth().drawWithCache {
        val result=layout
        data class Segment(val path:Path,val bounds:androidx.compose.ui.geometry.Rect,val rtl:Boolean)
        val cached=if(result==null)emptyList() else line.words.mapNotNull { word ->
            val from=word.from.coerceIn(0,line.cue.text.length)
            val to=word.to.coerceIn(from,line.cue.text.length)
            if(from==to)return@mapNotNull null
            val segments=mutableListOf<Segment>()
            var cursor=from
            while(cursor<to) {
                val row=result.getLineForOffset(cursor)
                val end=minOf(to,result.getLineEnd(row)).coerceAtLeast(cursor+1)
                val path=result.getPathForRange(cursor,end)
                segments+=Segment(path,path.getBounds(),result.getBidiRunDirection(cursor)==ResolvedTextDirection.Rtl)
                cursor=end
            }
            Triple(word,result.getPathForRange(from,to),segments)
        }
        onDrawWithContent {
            drawContent()
            if(result==null)return@onDrawWithContent
            val now=position.value
            if(now<line.cue.startOffsetMs || now-line.cue.startOffsetMs>=line.cue.durationMs)return@onDrawWithContent
            val completed=Path()
            for((word,full,segments) in cached) {
                val progress=word.progress(now)
                if(progress<=0f)continue
                if(progress>=1f){completed.addPath(full);continue}
                var remaining=segments.sumOf{it.bounds.width.toDouble()}.toFloat()*progress
                for(seg in segments) {
                    val width=seg.bounds.width
                    if(width<=0f)continue
                    if(remaining>=width)completed.addPath(seg.path)
                    else if(remaining>0f) {
                        val bounds=seg.bounds
                        clipPath(seg.path) {
                            clipRect(left=if(seg.rtl)bounds.right-remaining else bounds.left,top=bounds.top,
                                right=if(seg.rtl)bounds.right else bounds.left+remaining,bottom=bounds.bottom) {
                                drawText(result,color=lit)
                            }
                        }
                    }
                    remaining-=width
                }
            }
            clipPath(completed){drawText(result,color=lit)}
        }
    },color=Ink.copy(alpha=.35f),fontSize=fontSize.sp,lineHeight=(fontSize+if(focused)9 else 6).sp,fontWeight=FontWeight.Bold,
        fontFamily=appearance.font.family,textAlign=textAlign,onTextLayout={layout=it})
}

@Composable
private fun AdditionalLyrics(line:WordLyricLine,position:State<Long>,appearance:LyricsAppearance,
    alignment:TextAlign,selected:Boolean,focused:Boolean) {
    val tint=Ink.copy(alpha=if(selected).72f else .35f)
    val secondarySize=(appearance.size*.55f).toInt().coerceIn(13,22)
    if(appearance.showRomanization)line.romanization?.takeIf{it.isNotBlank()}?.let {
        Text(it,color=tint,fontSize=secondarySize.sp,textAlign=alignment,modifier=Modifier.fillMaxWidth().padding(top=5.dp))
    }
    if(appearance.showTranslation)line.translation?.takeIf{it.isNotBlank()}?.let {
        Text(it,color=tint,fontSize=secondarySize.sp,textAlign=alignment,modifier=Modifier.fillMaxWidth().padding(top=3.dp))
    }
    if(appearance.showBackground)line.background.forEach { vocal ->
        val active by remember(vocal,position){derivedStateOf {
            position.value>=vocal.cue.startOffsetMs && position.value-vocal.cue.startOffsetMs<vocal.cue.durationMs
        }}
        if(!focused || active) {
            Column(Modifier.fillMaxWidth().padding(top=5.dp,start=if(focused)0.dp else 10.dp)) {
                if(active && vocal.words.isNotEmpty())KaraokeLine(vocal,position,secondarySize,appearance,alignment)
                else Text(vocal.cue.text,color=tint,fontSize=secondarySize.sp,textAlign=alignment,modifier=Modifier.fillMaxWidth())
            }
        }
    }
}

private fun Modifier.lyricEdges():Modifier = graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Transparent,.07f to Color.Black,.84f to Color.Black,1f to Color.Transparent),
            blendMode=BlendMode.DstIn)
    }
