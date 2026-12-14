package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

@Composable
internal fun PlaybackArtistRow(artist:String, size:TextUnit, audio:ActiveAudioFormat?, onQuality:()->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(artist,Modifier.weight(1f,fill=false),color=Muted,fontSize=size,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(audio!=null) {
            Box(Modifier.glass(7,.85f)
                .background(Accent.copy(alpha=.12f))
                .clickable(role=Role.Button,onClickLabel="Playback quality details",onClick=onQuality)
                .padding(horizontal=5.dp,vertical=3.dp)) {
                Text(audio.badge,color=Accent,fontSize=10.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
            }
        }
    }
}

@Composable
internal fun PlaybackQualityContent(audio:ActiveAudioFormat,
    onClose:()->Unit,onChoose:(StreamOption)->Unit) {
    val options by PlaybackQualitySelection.options.collectAsState()
    val busy by PlaybackQualitySelection.busy.collectAsState()
    val message by PlaybackQualitySelection.message.collectAsState()
    val listing=options.takeIf{it.trackId==audio.trackId}
    val currentOption=if(audio.origin==PlaybackOrigin.YOUTUBE && audio.selection!=null)
        StreamOption(StreamChoice.entries.firstOrNull{it.quality==audio.selection} ?: StreamChoice.LARGE,
            audio.codec,audio.bitrateKbps,audio.itag,audio.sampleRateHz,audio.channels) else null
    val lossyOptions=distinctStreamOptions(listing?.options.orEmpty()+listOfNotNull(currentOption)
        .filterNot { actual -> listing?.options.orEmpty().any { it.matches(audio) } })
    val lossless=if(audio.origin==PlaybackOrigin.MONOCHROME || listing?.losslessAvailable==true)
        StreamOption(StreamChoice.LOSSLESS,"FLAC",audio.bitrateKbps.takeIf{audio.codec=="FLAC"}) else null
    val rows=listOfNotNull(lossless)+lossyOptions
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).animateContentSize()
        .padding(horizontal=22.dp).padding(bottom=22.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("Playback quality",color=Ink,fontSize=24.sp,fontWeight=FontWeight.Medium)
                if(audio.origin==PlaybackOrigin.YOUTUBE) {
                    Text("YouTube Music",color=Muted,fontSize=13.sp)
                }
            }
            GlassIcon(RecordIcons.Close,"Close playback quality",size=38,onClick=onClose)
        }
        Column(Modifier.fillMaxWidth().glass(22,1.05f)
            .background(Accent.copy(alpha=.065f)).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(audio.codec,color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                QualityTag(if(audio.hiRes)"HI-RES LOSSLESS" else if(audio.codec=="FLAC")"LOSSLESS" else "LOSSY")
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                QualityMetric("Sample rate",audio.sampleRateLabel ?: "Unknown",Modifier.weight(1f))
                QualityMetric(if(audio.codec=="FLAC")"Bit depth" else "Bitrate",
                    if(audio.codec=="FLAC")audio.bitDepth?.let { "$it-bit" } ?: "Not reported"
                    else audio.bitrateKbps?.let { "$it kbps" } ?: "Not reported",Modifier.weight(1f))
            }
            if(audio.codec=="FLAC") {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    QualityMetric("Channels",channelLabel(audio.channels),Modifier.weight(1f))
                    QualityMetric("PCM bitrate",audio.pcmBitrateKbps?.let { "$it kbps" } ?: "Not reported",Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    QualityMetric(if(audio.compressedFileAverage)"Compressed file average" else "Compressed bitrate",
                        audio.bitrateKbps?.let { "$it kbps" } ?: "Not reported",Modifier.weight(1f))
                }
            } else {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    QualityMetric("Channels",channelLabel(audio.channels),Modifier.weight(1f))
                    QualityMetric("Bit depth","Not applicable",Modifier.weight(1f))
                }
            }
        }
        Text("Available formats",color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
        rows.forEach { option -> key(option.choice,option.itag) {
            val active=option.matches(audio)
            val strength by animateFloatAsState(if(active)1.35f else .7f,label="quality glass")
            val tint by animateFloatAsState(if(active).12f else .015f,label="quality tint")
            Row(Modifier.fillMaxWidth().glass(18,strength)
                .background(Accent.copy(alpha=tint))
                .clickable(enabled=!busy,role=Role.RadioButton) { onChoose(option) }
                .semantics { this.selected=active }
                .padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(option.label,color=if(active)Accent else Ink,fontWeight=FontWeight.Medium,fontSize=15.sp)
                    Text(if(option.choice==StreamChoice.LOSSLESS) {
                        if(active)listOfNotNull("Lossless",audio.bitDepth?.let{"$it-bit"},audio.sampleRateLabel).joinToString(" · ")
                        else "Lossless · verified when prepared"
                    } else if(active)listOfNotNull("Lossy",audio.sampleRateLabel,channelLabel(audio.channels)).joinToString(" · ")
                    else listOfNotNull("Lossy",option.sampleRateLabel,
                        option.channels?.let(::channelLabel)).joinToString(" · "),color=Muted,fontSize=12.sp)
                }
                AnimatedVisibility(active,enter=fadeIn(),exit=fadeOut()) {
                    Icon(RecordIcons.Done,"Playing",Modifier.size(22.dp),tint=Accent)
                }
            }
        } }
        if(listing==null || listing.loading) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp),color=Accent,strokeWidth=2.dp)
                Text("Checking available formats…",color=Muted,fontSize=12.sp)
            }
        }
        if(busy) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp),color=Accent,strokeWidth=2.dp)
                Text(message ?: "Preparing audio without interrupting playback…",color=Muted,fontSize=12.sp)
            }
        } else if(message!=null)Text(message.orEmpty(),color=Muted,fontSize=12.sp)
        if(audio.codec=="FLAC")Text("PCM bitrate describes decoded audio. Compressed bitrate is the file average when available.",color=Muted,fontSize=12.sp)
        else Text("Bitrate describes the compressed stream. Lossy audio has no fixed source bit depth.",color=Muted,fontSize=12.sp)

    }
}

private fun channelLabel(channels:Int?):String = when(channels) {
    1->"Mono"
    2->"Stereo"
    null->"Not reported"
    else->"$channels channels"
}

@Composable
private fun QualityMetric(label:String,value:String,modifier:Modifier=Modifier) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(label,color=Muted,fontSize=11.sp)
        Text(value,color=Accent,fontSize=15.sp,fontWeight=FontWeight.Medium,maxLines=2)
    }
}

private data class ProgressSample(val position:Long,val duration:Long,val playing:Boolean,val speed:Float)

@Composable
internal fun rememberSmoothProgress(trackId:String,m:RoomModel):State<Float> {
    val animation=remember(trackId) { Animatable((m.position.toFloat()/m.duration.coerceAtLeast(1)).coerceIn(0f,1f)) }
    LaunchedEffect(trackId,m) {
        snapshotFlow { ProgressSample(m.position,m.duration,m.playing && !m.buffering,m.playbackSpeed) }
            .collectLatest { sample ->
                val duration=sample.duration.coerceAtLeast(1)
                val actual=(sample.position.toFloat()/duration).coerceIn(0f,1f)
                // Snap on seeks, track changes or pauses; interpolate only normal playback ticks.
                if(!sample.playing || abs(animation.value-actual)*duration>450f) animation.snapTo(actual)
                if(sample.playing && sample.duration>0) {
                    val target=((sample.position+180f*sample.speed)/duration).coerceIn(0f,1f)
                    animation.animateTo(target,tween(180,easing=LinearEasing))
                }
            }
    }
    return animation.asState()
}

@Composable
internal fun SmoothPlayerSeek(trackId:String,m:RoomModel,progress:State<Float>,onSeek:(Float)->Unit) {
    var dragging by remember(trackId){mutableStateOf(false)}
    var draft by remember(trackId){mutableFloatStateOf(0f)}
    var pending by remember(trackId){mutableStateOf<Float?>(null)}
    LaunchedEffect(trackId,pending) {
        val target=pending ?: return@LaunchedEffect
        withTimeoutOrNull(1500) {
            snapshotFlow { abs(m.position-target*m.duration)<500f }.first { it }
        }
        pending=null
    }
    // Keep the committed preview in place until the controller acknowledges the seek.
    LiquidGlassSeekBar(value=if(dragging)draft else pending ?: progress.value,
        onValueChange={pending=null;dragging=true;draft=it},
        onValueChangeFinished={if(dragging){pending=draft;onSeek(draft)};dragging=false},
        enabled=m.duration>0,modifier=Modifier.fillMaxWidth())
    val preview=if(dragging)draft else pending
    Row(Modifier.fillMaxWidth().height(22.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween) {
        Text(time(preview?.let{(it*m.duration).toLong()} ?: m.position),fontSize=12.sp,color=Muted)
        Text(time(m.duration),fontSize=12.sp,color=Muted)
    }
}
