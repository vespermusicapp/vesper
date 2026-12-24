package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import `in`.nishantapps.vesper.ui.theme.LocalAppFont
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
            // Do not inherit the much taller Material body line height at badge size.
            // Keep the touch region separate from the compact visible pill.
            Box(Modifier.heightIn(min=28.dp)
                .semantics{contentDescription=audio.badge}
                .clickable(role=Role.Button,onClickLabel=stringResource(R.string.ui_playback_quality_details),onClick=onQuality),
                contentAlignment=Alignment.Center) {
                Row(Modifier.clip(RoundedCornerShape(7.dp))
                    .background(Ink.copy(alpha=.065f))
                    .heightIn(min=22.dp).padding(horizontal=6.dp,vertical=3.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    Icon(qualityIcon(audio.codec),null,Modifier.size(14.dp),tint=Muted)
                    Text(audio.codec,color=Muted,maxLines=1,
                        style=TextStyle(fontFamily=LocalAppFont.current,fontSize=11.sp,
                            fontWeight=FontWeight.Medium,lineHeight=14.sp,letterSpacing=0.sp,
                            platformStyle=PlatformTextStyle(includeFontPadding=false),
                            lineHeightStyle=LineHeightStyle(LineHeightStyle.Alignment.Center,LineHeightStyle.Trim.None)))
                }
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
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal=20.dp).padding(bottom=20.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_playback_quality),Modifier.weight(1f),color=Ink,fontSize=22.sp,fontWeight=FontWeight.SemiBold)
            if(busy || (audio.origin!=PlaybackOrigin.LOCAL && (listing==null || listing.loading))) {
                CircularProgressIndicator(Modifier.padding(end=12.dp).size(16.dp)
                    .semantics { contentDescription=if(busy)appText(R.string.ui_preparing_audio) else appText(R.string.ui_checking_available_formats) },
                    color=Accent,strokeWidth=2.dp)
            }
            GlassIcon(RecordIcons.Close,stringResource(R.string.ui_close_playback_quality),size=36,onClick=onClose)
        }
        CurrentQualitySummary(audio)
        if(rows.isNotEmpty() || audio.origin!=PlaybackOrigin.LOCAL) {
            HorizontalDivider(color=Muted.copy(alpha=.16f))
            Text(stringResource(R.string.ui_available_formats),color=Muted,fontSize=13.sp,fontWeight=FontWeight.Medium,
                modifier=Modifier.padding(horizontal=8.dp))
            Column(Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement=Arrangement.spacedBy(2.dp)) {
                rows.forEach { option -> key(option.choice,option.codec,option.itag,option.kbps.takeIf { option.itag==null && option.choice!=StreamChoice.LOSSLESS }) {
                    QualityFormatRow(option,audio,busy,onChoose)
                } }
            }
        }
        // Keep genuine failures visible; progress belongs in the header, not a footer.
        if(!busy && message!=null && !message.orEmpty().startsWith("Switched to",ignoreCase=true))
            Text(message.orEmpty(),color=Muted,fontSize=12.sp,
                modifier=Modifier.padding(horizontal=8.dp))
    }
}

private fun qualityIcon(codec:String)=when(codec) {
    "FLAC" -> RecordIcons.QualityLossless
    "Opus" -> RecordIcons.QualityWave
    else -> RecordIcons.QualityAudioFile
}

@Composable
private fun CurrentQualitySummary(audio:ActiveAudioFormat) {
    val source=when(audio.origin) {
        PlaybackOrigin.YOUTUBE -> "YouTube Music"
        PlaybackOrigin.MONOCHROME -> "Lossless stream"
        PlaybackOrigin.LOCAL -> "On device"
    }
    val kind=when {
        audio.hiRes -> "Hi-res lossless"
        audio.codec=="FLAC" -> "Lossless"
        else -> "Lossy"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Icon(if(audio.origin==PlaybackOrigin.YOUTUBE)RecordIcons.YouTube else qualityIcon(audio.codec),
                null,Modifier.size(16.dp),tint=Muted)
            Text(source,color=Muted,fontSize=12.sp)
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.ui_current_format),color=Accent,fontSize=12.sp,fontWeight=FontWeight.Medium)
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(audio.codec,color=Ink,fontSize=25.sp,fontWeight=FontWeight.SemiBold)
            Text(kind,color=Accent,fontSize=12.sp,fontWeight=FontWeight.Medium)
        }
        Text(listOfNotNull(audio.sampleRateLabel ?: stringResource(R.string.ui_sample_rate_unknown),
            if(audio.codec=="FLAC")audio.bitDepth?.let{"$it-bit"} ?: "Bit depth not reported"
            else audio.bitrateKbps?.let{"$it kbps"} ?: "Bitrate not reported",
            channelLabel(audio.channels)).joinToString(" · "),color=Muted,fontSize=13.sp)
        if(audio.codec=="FLAC") {
            Text(listOf(
                (audio.bitrateKbps?.let{"$it kbps"} ?: "Not reported")+
                    if(audio.compressedFileAverage)" compressed avg." else " compressed",
                (audio.pcmBitrateKbps?.let{"$it kbps"} ?: "Not reported")+" PCM"
            ).joinToString(" · "),color=Muted,fontSize=12.sp)
        }
    }
}

@Composable
private fun QualityFormatRow(option:StreamOption,audio:ActiveAudioFormat,busy:Boolean,
    onChoose:(StreamOption)->Unit) {
    // A requested stream is not selected until the decoder reports it active.
    val active=option.matches(audio)
    val highlight by animateFloatAsState(if(active)1f else 0f,tween(220),label="quality selection")
    val checkScale by animateFloatAsState(if(active)1f else .78f,tween(220),label="quality tick")
    val accent=Accent
    val ink=Ink
    val muted=Muted
    val titleColor by animateColorAsState(if(active)accent else ink,tween(220),label="quality label")
    val iconColor by animateColorAsState(if(active)accent else muted,tween(220),label="quality icon")
    val details=if(option.choice==StreamChoice.LOSSLESS) {
        if(active)listOfNotNull("Lossless",audio.bitDepth?.let{"$it-bit"},audio.sampleRateLabel).joinToString(" · ")
        else "Lossless · verified when prepared"
    } else if(active)listOfNotNull("Lossy",audio.sampleRateLabel,channelLabel(audio.channels)).joinToString(" · ")
    else listOfNotNull("Lossy",option.sampleRateLabel,option.channels?.let(::channelLabel)).joinToString(" · ")
    Row(Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .background(accent.copy(alpha=.13f*highlight))
        .selectable(selected=active,enabled=!busy && !active,role=Role.RadioButton) { onChoose(option) }
        .heightIn(min=54.dp).padding(horizontal=10.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Icon(qualityIcon(option.codec),null,Modifier.size(23.dp),tint=iconColor)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(option.label,color=titleColor,fontWeight=FontWeight.Medium,fontSize=15.sp)
            Text(details,color=muted,fontSize=12.sp)
        }
        // Reserve the tick slot even when not selected so labels never shift.
        Box(Modifier.size(25.dp),contentAlignment=Alignment.Center) {
            Box(Modifier.size(24.dp).graphicsLayer {
                alpha=highlight;scaleX=checkScale;scaleY=checkScale
            },contentAlignment=Alignment.Center) {
                Icon(RecordIcons.QualityCheck,null,Modifier.size(23.dp),tint=accent)
            }
        }
    }
}

private fun channelLabel(channels:Int?):String = when(channels) {
    1->"Mono"
    2->"Stereo"
    null->"Not reported"
    else->"$channels channels"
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
internal fun SmoothPlayerSeek(trackId:String,m:RoomModel,progress:State<Float>,onSeek:(Float)->Unit,compact:Boolean=false,
    bottomActions:(@Composable RowScope.()->Unit)?=null) {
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
        enabled=m.duration>0,modifier=Modifier.fillMaxWidth(),compact=compact)
    val preview=if(dragging)draft else pending
    Row(Modifier.fillMaxWidth().height(if(bottomActions==null)22.dp else 44.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween) {
        Text(time(preview?.let{(it*m.duration).toLong()} ?: m.position),fontSize=12.sp,color=Muted)
        if(bottomActions!=null)Row(Modifier.weight(1f),horizontalArrangement=Arrangement.Center,
            verticalAlignment=Alignment.CenterVertically,content=bottomActions)
        Text(time(m.duration),fontSize=12.sp,color=Muted)
    }
}
