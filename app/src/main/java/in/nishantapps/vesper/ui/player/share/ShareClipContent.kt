package `in`.nishantapps.vesper.ui.player.share

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import `in`.nishantapps.vesper.R
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.ui.localization.uiText
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.*
import androidx.media3.transformer.Composition as MediaComposition
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.artwork.openCoverStream
import `in`.nishantapps.vesper.playback.remoteMediaUri
import `in`.nishantapps.vesper.playback.playbackItem
import `in`.nishantapps.vesper.ui.components.*
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID
import kotlin.math.roundToLong

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun ShareClipContent(m:RoomModel,song:Record,storyTarget:ClipShareTarget?=null) {
    val context=LocalContext.current
    val brand=remember(context) {
        Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888).also { bitmap ->
            requireNotNull(context.getDrawable(R.drawable.ic_vesper)).mutate().apply {
                setBounds(0,0,128,128)
                draw(Canvas(bitmap))
            }
        }
    }
    val track=song.tracks.singleOrNull()
    val isRemote=track?.isRemoteTrack==true
    val localUri=if(!isRemote)track?.uri?.let(Uri::parse)?.takeIf { it.scheme in setOf("content","file") } else null
    val remoteUri=if(isRemote)track?.remoteMediaUri() else null
    if(track==null || (!isRemote && localUri==null) || (isRemote && remoteUri==null)) {
        Text(stringResource(R.string.ui_video_export_needs_a_local_audio_file_or_a_youtube_music_track),color=Muted)
        return
    }
    // Keep the existing local/remote playback path, including account validation.
    val clipUri=remoteUri ?: localUri ?: return
    val remoteAudio=remember(song.id,m.youtubeAccountRevision) { if(isRemote)ClipRemoteAudio(context.applicationContext) else null }
    val sourceItem=remember(song.id,track.id,m.youtubeAccountRevision) {
        playbackItem(context,song,track)
    } ?: return
    DisposableEffect(remoteAudio) { onDispose { remoteAudio?.close() } }
    var duration by remember(song.id) { mutableLongStateOf(0L) }
    var cover by remember(song.id) { mutableStateOf<Bitmap?>(null) }
    var prepared by remember(song.id) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var start by remember(song.id) { mutableLongStateOf(0L) }
    var seconds by remember { mutableIntStateOf(15) }
    var mode by remember { mutableStateOf(ClipMode.BOTH) }
    var ratio by remember { mutableStateOf(ClipRatio.STORY) }
    // Timed lyrics come automatically from the lyrics APIs (see
    // RoomModel.fetchClipLyrics). The user never uploads an LRC file.
    var apiCues by remember(song.id) { mutableStateOf<List<ClipCue>?>(null) }
    var lyricsLoading by remember(song.id) { mutableStateOf(true) }
    LaunchedEffect(song.id,track.id,m.youtubeAccountRevision) {
        apiCues=null
        lyricsLoading=true
        try {
            val result=m.fetchClipLyrics(song,track)
            apiCues=clipCues(result)
        } catch(e:CancellationException){throw e}
        catch(e:Exception){apiCues=emptyList()}
        finally { lyricsLoading=false }
    }
    val cues=apiCues.orEmpty()
    val needsLyrics=mode!=ClipMode.PLAYER
    val length=minOf(seconds*1000L,duration,MAX_CLIP_DURATION_MS).coerceAtLeast(0L)
    val maxStart=(duration-length).coerceAtLeast(0)
    val startMs=start.coerceIn(0,maxStart)
    val reactive=m.motionBackground && m.backgroundPreferences.mode.fluid
    data class EnergyResult(val start:Long,val length:Long,val revision:Long,val file:File,val values:List<Float>)
    var analysis by remember(song.id) { mutableStateOf<EnergyResult?>(null) }
    var preparingAudio by remember { mutableStateOf(false) }
    var analysisError by remember { mutableStateOf<String?>(null) }
    var retryAudio by remember { mutableIntStateOf(0) }
    val accountRevision=m.youtubeAccountRevision
    val matching=analysis?.takeIf { it.start==startMs && it.length==length &&
        it.revision==accountRevision && it.file.isFile }
    val energyReady=matching!=null
    val energy=matching?.values.orEmpty()
    // One clipped AAC input for analysis, preview and final muxing. No full-track
    // copy, no new network extraction path, and no file in the Downloads library.
    LaunchedEffect(sourceItem,startMs,length,reactive,prepared,retryAudio,accountRevision) {
        analysis?.file?.delete();analysis=null;analysisError=null
        if(!prepared || length<=0) { preparingAudio=false;return@LaunchedEffect }
        preparingAudio=true
        var temp:File?=null
        var retained=false
        try {
            delay(350)
            val dir=File(context.cacheDir,"clip-audio").apply{mkdirs()}
            dir.listFiles()?.filter { it.isFile && it.lastModified()<System.currentTimeMillis()-24*60*60*1000L }
                ?.forEach { it.delete() }
            temp=File(dir,"audio-${UUID.randomUUID()}.m4a")
            val clipped=sourceItem.buildUpon().setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs)
                    .setEndPositionMs(startMs+length).build()).build()
            val result=withTimeout(if(length>30_000L)150_000L else 90_000L) { prepareClipAudio(context,clipped,remoteAudio,temp) }
            require(temp.isFile && temp.length()>0 && result.audioMimeType!=null) { "No audio output" }
            // Prevent accidental use of an untrimmed source. The encoder may
            // add a little AAC padding, but the segment must be the requested length.
            val actual=withContext(Dispatchers.IO) {
                val retriever=MediaMetadataRetriever()
                try {
                    retriever.setDataSource(temp.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        ?: error("Unknown audio duration")
                } finally { retriever.release() }
            }
            require(isExpectedClipDuration(length,actual)) { "Clip duration mismatch" }
            val values=if(reactive)try {
                withContext(Dispatchers.IO) { clipAudioEnergy(context,Uri.fromFile(temp),0,minOf(length,actual)) }
            } catch(e:CancellationException){throw e}
            catch(e:Exception){
                analysisError="Audio energy analysis failed (${e.javaClass.simpleName}); video export is still available."
                emptyList()
            } else emptyList()
            ensureActive()
            analysis=EnergyResult(startMs,length,accountRevision,temp,values)
            retained=true
        } catch(e:TimeoutCancellationException) {
            analysisError="Audio preparation timed out. Retry or choose a shorter clip."
        } catch(e:CancellationException){throw e}
        catch(e:Exception) {
            // Error types/codes only; do not expose signed URLs or account data.
            analysisError=if(e is ExportException)"Audio preparation failed: ${e.errorCodeName} (${e.errorCode})."
                else "Audio preparation failed (${e.javaClass.simpleName})."
        } finally {
            if(!retained)temp?.delete()
            preparingAudio=false
        }
    }
    val style=ClipStyle(song,m.playerLayout,m.backgroundPreferences,m.motionBackground,m.lyricsAppearance,mode,ratio,
        startMs,length,duration,cues,energy)
    var preview by remember { mutableStateOf<ExoPlayer?>(null) }
    var previewTime by remember { mutableLongStateOf(0L) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var export by remember { mutableStateOf<Transformer?>(null) }
    var exportFile by remember { mutableStateOf<File?>(null) }
    var seedFile by remember { mutableStateOf<File?>(null) }
    var completedFile by remember { mutableStateOf<File?>(null) }
    var progress by remember { mutableIntStateOf(0) }

    fun stopPreview() { preview?.release();preview=null;previewTime=0 }
    fun cancelExport() {
        val current=export
        export=null
        current?.cancel()
        seedFile?.delete();seedFile=null
        exportFile?.delete();exportFile=null
    }
    fun share(file:File) {
        try {
            val content=FileProvider.getUriForFile(context,context.packageName+".clips",file)
            val send=Intent(Intent.ACTION_SEND).setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM,content)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData=ClipData.newRawUri("Vesper clip",content)
            if(storyTarget!=null) {
                val target=if(storyTarget.story)Intent("com.instagram.share.ADD_TO_STORY")
                    .setDataAndType(content,"video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .apply { clipData=ClipData.newRawUri("Vesper clip",content) }
                    else Intent(send)
                val component=storyTarget.component
                val destination=if(component!=null)target.setComponent(component)
                    else if(storyTarget.packageName!=null)Intent.createChooser(target.setPackage(storyTarget.packageName),appText(R.string.ui_share_music_clip))
                    else Intent.createChooser(target,appText(R.string.ui_share_music_clip))
                try { context.startActivity(destination) } catch(_:android.content.ActivityNotFoundException) {
                    context.startActivity(Intent.createChooser(send,appText(R.string.ui_share_music_clip)))
                } catch(_:SecurityException) {
                    context.startActivity(Intent.createChooser(send,appText(R.string.ui_share_music_clip)))
                }
            } else context.startActivity(Intent.createChooser(send,appText(R.string.ui_share_music_clip)))
        } catch(e:Exception) { error=appText(R.string.ui_couldn_t_open_the_android_share_menu) }
    }
    DisposableEffect(song.id) {
        onDispose { stopPreview();cancelExport();analysis?.file?.delete() }
    }
    LaunchedEffect(accountRevision) { stopPreview();cancelExport() }
    LaunchedEffect(song.id,clipUri,isRemote) {
        prepared=false
        try {
            if(isRemote) {
                // Prefer the actual current player duration over rounded catalog seconds.
                val bitmap=withContext(Dispatchers.IO) {
                    runCatching {
                        song.artworkUri(context)?.let { art ->
                            openCoverStream(context,art)?.use { BitmapFactory.decodeStream(it) }
                        }
                    }.getOrNull()
                }
                duration=if(m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id && m.duration>0)
                    m.duration else track.seconds.toLong()*1000L
                cover=bitmap
                start=if(m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id)
                    (m.position-3000).coerceAtLeast(0L) else 0L
                prepared=true
                if(duration<=0)error=appText(R.string.ui_song_duration_unavailable_play_the_track_in_vesper_first_then)
            } else {
                val uri=localUri ?: return@LaunchedEffect
                val result=withContext(Dispatchers.IO) {
                    val retriever=MediaMetadataRetriever()
                    val ms=try {
                        retriever.setDataSource(context,uri)
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } finally { retriever.release() }
                    val bitmap=runCatching {
                        song.artworkUri(context)?.let { art ->
                            openCoverStream(context,art)?.use { BitmapFactory.decodeStream(it) }
                        }
                    }.getOrNull()
                    ms to bitmap
                }
                duration=result.first
                cover=result.second
                start=if(m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id)
                    (m.position-3000).coerceAtLeast(0L) else 0L
                prepared=true
                if(duration<=0)error=appText(R.string.ui_couldn_t_read_audio_duration)
            }
        } catch(e:CancellationException){throw e}
        catch(e:Exception){error=if(isRemote)appText(R.string.ui_couldn_t_load_this_youtube_music_track) else appText(R.string.ui_couldn_t_read_this_local_audio_file)}
    }
    // The preview uses the exact same renderer as the encoded video.
    LaunchedEffect(style,cover,prepared,preview) {
        if(!prepared || length<=0)return@LaunchedEffect
        val renderer=withContext(Dispatchers.Default){ClipRender(style,cover,brand,preview=true)}
        while(isActive) {
            val frameStarted=android.os.SystemClock.elapsedRealtime()
            val player=preview
            val elapsed=(player?.currentPosition ?: 0L).coerceIn(0,length)
            previewTime=elapsed
            image=withContext(Dispatchers.Default){renderer.render(elapsed).copy(Bitmap.Config.ARGB_8888,false)}
            if(player==null)break
            if(player.playerError!=null) { error=appText(R.string.ui_couldn_t_preview_this_clip);stopPreview();break }
            if(player.playbackState==Player.STATE_ENDED || elapsed>=length) { stopPreview();break }
            delay((33L-(android.os.SystemClock.elapsedRealtime()-frameStarted)).coerceAtLeast(1L))
        }
    }
    LaunchedEffect(export) {
        val active=export ?: return@LaunchedEffect
        val holder=ProgressHolder()
        while(isActive && export===active) {
            if(active.getProgress(holder)==Transformer.PROGRESS_STATE_AVAILABLE)progress=holder.progress
            delay(200)
        }
    }
    fun mediaClip()=MediaItem.Builder().setUri(Uri.fromFile(requireNotNull(matching).file)).build()
    val busy=export!=null
    val valid=prepared && energyReady && length>0 && (mode!=ClipMode.LYRICS || (!lyricsLoading && cues.isNotEmpty()))
    fun togglePreview() {
        if(preview!=null)stopPreview()
        else try {
            if(m.playing)m.toggle()
            preview=ExoPlayer.Builder(context).build().apply {
                setMediaItem(mediaClip());prepare();playWhenReady=true
            }
        } catch(e:Exception){stopPreview();error=appText(R.string.ui_couldn_t_preview_this_clip)}
    }
    fun time(ms:Long)="%d:%02d".format(ms/60000,ms/1000%60)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Cover(song,Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)),description=null)
            Column(Modifier.weight(1f)) {
                Text(song.title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(song.artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Text(stringResource(R.string.ui_720p_30_fps),color=Muted,fontSize=11.sp)
        }
        Box(Modifier.fillMaxWidth().heightIn(min=100.dp,max=350.dp),contentAlignment=Alignment.Center) {
            val bitmap=image
            if(bitmap!=null) {
                Image(bitmap.asImageBitmap(),stringResource(R.string.ui_clip_preview),Modifier.heightIn(max=350.dp)
                    .aspectRatio(ratio.w.toFloat()/ratio.h).clip(RoundedCornerShape(18.dp)))
            } else if(error==null)CircularProgressIndicator(Modifier.size(28.dp),color=Accent)
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ui_value_value_044740d93 , (time(startMs)).toString(), (time(startMs+length)).toString()),Modifier.weight(1f),color=Ink,fontSize=13.sp,fontWeight=FontWeight.Medium)
            Text(time(duration),color=Muted,fontSize=12.sp)
        }
        LiquidGlassSeekBar(if(maxStart>0)startMs.toFloat()/maxStart else 0f,
            {stopPreview();start=(it*maxStart).roundToLong()},onValueChangeFinished={},
            enabled=!busy && maxStart>0,modifier=Modifier.fillMaxWidth(),compact=true,description=stringResource(R.string.ui_clip_start_position))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Icon(RecordIcons.History,stringResource(R.string.ui_clip_duration),Modifier.size(22.dp),tint=Muted)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf(listOf(5,10,15),listOf(30,45,60)).forEach { durations ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        durations.forEach { n ->
                            ClipChoice(if(n==60)stringResource(R.string.ui_1_min) else stringResource(R.string.ui_values , (n).toString()),seconds==n,!busy,Modifier.weight(1f)){
                                stopPreview();seconds=n
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            ClipRatio.entries.forEach { value ->
                ClipChoice(value.label,ratio==value,!busy,Modifier.weight(1f),ratio=value){stopPreview();ratio=value}
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            ClipMode.entries.forEach { value ->
                val icon=when(value){ClipMode.PLAYER->SongMenuIcons.Album;ClipMode.LYRICS->RecordIcons.Lyrics;ClipMode.BOTH->RecordIcons.Radio}
                ClipChoice(value.label,mode==value,!busy,Modifier.weight(1f),icon=icon){stopPreview();mode=value}
            }
        }
        if(needsLyrics) {
            val hasWords=cues.any{it.words.isNotEmpty()}
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(lyricsLoading)CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp,color=Accent)
                else Icon(if(hasWords)RecordIcons.QualityWave else RecordIcons.Lyrics,null,Modifier.size(19.dp),tint=Muted)
                Text(when {
                    lyricsLoading->stringResource(R.string.ui_loading_lyrics)
                    cues.isEmpty()->stringResource(R.string.ui_no_timed_lyrics_minimal_and_hybrid_remain_available)
                    hasWords->stringResource(R.string.ui_word_timed_lyrics)
                    else->stringResource(R.string.ui_line_timed_lyrics)
                },color=Muted,fontSize=12.sp)
            }
        }
        if(preparingAudio) {
            LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
            Text(stringResource(R.string.ui_preparing_audio_2fd52ac9a),color=Muted,fontSize=12.sp)
        }
        analysisError?.let {
            Text(it,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
            GlassActionButton(onClick={stopPreview();retryAudio++},enabled=!busy && !preparingAudio){
                Icon(RecordIcons.Sync,null,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text(stringResource(R.string.ui_retry))
            }
        }
        if(preview!=null)Text("${time(previewTime)} / ${time(length)}",color=Muted,fontSize=12.sp)
        if(busy) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress={progress/100f},modifier=Modifier.weight(1f),color=Accent)
                Text("${progress}%",color=Muted,fontSize=12.sp)
                IconButton(onClick={cancelExport()}){Icon(SongMenuIcons.Close,stringResource(R.string.ui_cancel_export),tint=Ink)}
            }
        } else {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            GlassActionButton(onClick={togglePreview()},enabled=valid,modifier=Modifier.width(58.dp)
                .semantics{contentDescription=if(preview!=null)appText(R.string.ui_stop_preview) else appText(R.string.ui_preview_with_audio)}) {
                Icon(if(preview!=null)RecordIcons.Pause else RecordIcons.Play,null,Modifier.size(23.dp),tint=Ink)
            }
            GlassActionButton(enabled=valid,modifier=Modifier.weight(1f),onClick={
                stopPreview();error=null;progress=0
                try {
                    val dir=File(context.cacheDir,"shared-clips").apply{mkdirs()}
                    dir.listFiles()?.filter{it.isFile && it.lastModified()<System.currentTimeMillis()-24*60*60*1000L}?.forEach{it.delete()}
                    val id=UUID.randomUUID().toString()
                    val output=File(dir,"vesper-$id.mp4")
                    val seed=File(dir,"seed-$id.png")
                    exportFile=output;seedFile=seed
                    val blank=Bitmap.createBitmap(ratio.w,ratio.h,Bitmap.Config.ARGB_8888)
                    blank.eraseColor(android.graphics.Color.BLACK)
                    seed.outputStream().use{check(blank.compress(Bitmap.CompressFormat.PNG,100,it))}
                    blank.recycle()
                    val renderer=ClipRender(style,cover,brand)
                    val overlay=object:BitmapOverlay() {
                        override fun getBitmap(presentationTimeUs:Long):Bitmap=renderer.render(presentationTimeUs/1000)
                    }
                    val video=EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(seed))
                        .setMimeType("image/png").setImageDurationMs(length).build()).setDurationUs(length*1000).setFrameRate(30)
                        .setEffects(Effects(emptyList(),listOf(OverlayEffect(listOf(overlay))))).build()
                    val audio=EditedMediaItem.Builder(mediaClip()).setRemoveVideo(true).build()
                    val composition=MediaComposition.Builder(listOf(EditedMediaItemSequence(listOf(video)),EditedMediaItemSequence(listOf(audio)))).build()
                    val builder=Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC).setPortraitEncodingEnabled(true)
                    val transformer=builder
                        .addListener(object:Transformer.Listener {
                            override fun onCompleted(composition:MediaComposition,exportResult:ExportResult) {
                                if(exportFile!=output)return
                                seed.delete();seedFile=null;exportFile=null;export=null
                                if(output.isFile && output.length()>0 &&
                                    exportResult.videoFrameCount>0 && exportResult.audioMimeType!=null) {
                                    completedFile=output;share(output)
                                } else {
                                    output.delete()
                                    error=appText(R.string.ui_export_did_not_contain_both_audio_and_video_try_again)
                                }
                            }
                            override fun onError(composition:MediaComposition,exportResult:ExportResult,exportException:ExportException) {
                                if(exportFile!=output)return
                                seed.delete();output.delete();seedFile=null;exportFile=null;export=null
                                error=appText(R.string.ui_video_export_failed_value_value , (exportException.errorCodeName).toString(), (exportException.errorCode).toString())
                            }
                        }).build()
                    export=transformer
                    transformer.start(composition,output.absolutePath)
                } catch(e:Exception){cancelExport();error=appText(R.string.ui_couldn_t_start_video_export_value , (e.javaClass.simpleName).toString())}
            }) {
                Icon(SongMenuIcons.ShareExternal,null,Modifier.size(20.dp));Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_export_share))
            }
            }
            completedFile?.takeIf{it.exists()}?.let{file ->
                GlassActionButton(onClick={share(file)},modifier=Modifier.fillMaxWidth()){Icon(SongMenuIcons.Share,null,Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text(stringResource(R.string.ui_share_last_clip))}
            }
        }
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        if(busy)Text(stringResource(R.string.ui_keep_this_sheet_open_while_exporting),color=Muted,fontSize=12.sp)
    }
}

@Composable
private fun ClipChoice(label:String,active:Boolean,enabled:Boolean,modifier:Modifier=Modifier,
                       icon:ImageVector?=null,ratio:ClipRatio?=null,onClick:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,spring(dampingRatio=.82f,stiffness=450f),label="clip choice")
    val tint=if(active)Accent else Muted
    Column(modifier.heightIn(min=if(icon!=null || ratio!=null)64.dp else 44.dp)
        .graphicsLayer{alpha=if(enabled)1f else .45f;scaleX=1f-.035f*amount;scaleY=scaleX}
        .adaptiveFocusOutline(14).clip(RoundedCornerShape(14.dp))
        .background(Ink.copy(alpha=if(active).10f else .035f+.045f*amount))
        .semantics{selected=active}
        .clickable(enabled=enabled,interactionSource=interaction,indication=null,role=Role.RadioButton,onClick=onClick)
        .padding(horizontal=3.dp,vertical=9.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        if(icon!=null)Icon(icon,null,Modifier.size(22.dp),tint=tint)
        if(ratio!=null) {
            val scale=24f/maxOf(ratio.w,ratio.h)
            Box(Modifier.height(25.dp),contentAlignment=Alignment.Center) {
                androidx.compose.foundation.Canvas(Modifier.size((ratio.w*scale).dp,(ratio.h*scale).dp)) {
                    drawRoundRect(tint,cornerRadius=androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                        style=androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                }
            }
        }
        if(icon!=null || ratio!=null)Spacer(Modifier.height(4.dp))
        Text(uiText(label),color=if(active)Accent else Ink,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1)
    }
}
