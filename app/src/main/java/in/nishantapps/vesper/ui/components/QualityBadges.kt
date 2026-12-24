package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.ui.localization.uiText

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.downloads.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The available qualities of one track, shown in album, playlist, queue and search rows.
 * Verified bitrates come from the formats the provider actually returned; until a track has
 * been resolved no quality badge is rendered.
 */
@Composable
internal fun QualityBadges(m:RoomModel,track:Track,modifier:Modifier=Modifier) {
    val profile=m.qualityProfileFor(track) ?: return
    QualityBadges(profile,modifier,onClick={m.openQualityDetails(track,profile)})
}

@Composable
internal fun QualityBadges(profile:TrackQualityProfile,modifier:Modifier=Modifier,onClick:(()->Unit)?=null) {
    val labels=profile.detailBadgeLabels()
    if(labels.isEmpty())return
    Row(modifier.then(if(onClick!=null)Modifier.clickable(role=Role.Button,onClickLabel=stringResource(R.string.ui_audio_quality_details),onClick=onClick) else Modifier)
        .semantics { contentDescription=appText(R.string.ui_observed_audio_quality)+labels.joinToString(", ") },
        horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically) {
        labels.forEachIndexed { index,label ->
            QualityPill(label,profile.verified && index==labels.lastIndex)
        }
        if(profile.verified && labels.size==1)profile.highest?.codec?.takeIf{it.isNotBlank()}?.let{codec->
            Text(codec,color=Muted,fontSize=9.sp,fontWeight=FontWeight.Medium,maxLines=1)
        }
    }
}

@Composable
internal fun QualityDetailsContent(track:Track,profile:TrackQualityProfile,onClose:()->Unit,loading:Boolean=false,error:String?=null,onRefresh:()->Unit={}) {
    val observed=profile.verified
    val single=observed && profile.bitrates.distinct().size<=1
    val tiers=if(!observed)emptyList() else if(single)listOfNotNull(profile.highest)
        else DownloadQuality.ladder.mapNotNull(profile::tier).distinctBy{it.kbps to it.codec}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start=22.dp,end=22.dp,top=8.dp,bottom=20.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.ui_audio_quality),color=Ink,fontSize=21.sp,fontWeight=FontWeight.Medium)
                Text(track.title,color=Muted,fontSize=13.sp,maxLines=2)
            }
            GlassIcon(RecordIcons.Close,stringResource(R.string.ui_close_audio_quality),size=36,onClick=onClose)
        }
        Spacer(Modifier.height(12.dp))
        tiers.forEachIndexed{index,tier->
            if(index>0)HorizontalDivider(color=Ink.copy(alpha=.08f))
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(vertical=7.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Text(if(single)stringResource(R.string.ui_audio_format) else uiText(tier.quality.label)+stringResource(R.string.ui_quality),
                        color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium)
                    val codec=tier.codec.takeIf{it.isNotBlank()}
                    val encoding=encodingLabel(tier.codec)
                    val details=listOfNotNull(codec,encoding.takeIf{it!="Unknown"}?.removeSuffix(" encoding"))
                    if(details.isNotEmpty())Text(details.joinToString(" · "),color=Muted,fontSize=11.sp)
                }
                Text(tier.kbps.toString()+stringResource(R.string.ui_kbps),color=Accent,fontSize=15.sp,fontWeight=FontWeight.Medium)
            }
        }
        if(loading || tiers.isEmpty() || error!=null) {
            Spacer(Modifier.height(8.dp))
            Text(if(loading)stringResource(R.string.ui_checking_quality) else if(error!=null && tiers.isNotEmpty())stringResource(R.string.ui_showing_saved_quality_details)
                else error ?: stringResource(R.string.ui_quality_unavailable),color=Muted,fontSize=12.sp)
        }
        if(error!=null && !loading) {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.ui_retry),Modifier.clickable(role=Role.Button,onClick=onRefresh).padding(vertical=10.dp),
                color=Accent,fontSize=13.sp,fontWeight=FontWeight.Medium)
        }
    }
}

@Composable
private fun QualityPill(text:String,highlighted:Boolean) {
    Box(Modifier.clip(RoundedCornerShape(4.dp))
        .background(if(highlighted)Accent.copy(alpha=.20f) else Ink.copy(alpha=.08f))
        .padding(horizontal=3.dp,vertical=2.dp)) {
        Text(text,color=if(highlighted)Accent else Muted,fontSize=9.sp,fontWeight=FontWeight.Medium,
            maxLines=1)
    }
}

/** A single pill used where a full ladder would not fit, such as a downloaded copy. */
@Composable
internal fun QualityTag(text:String,modifier:Modifier=Modifier) {
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(Accent.copy(alpha=.16f))
        .padding(horizontal=5.dp,vertical=1.dp)) {
        Text(text,color=Accent,fontSize=8.sp,fontWeight=FontWeight.Medium,maxLines=1)
    }
}
