package `in`.nishantapps.vesper.ui.insights

import `in`.nishantapps.vesper.ui.localization.uiText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.playback.insights.*
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter

private fun duration(ms:Long):String {
    val minutes=ms/60000
    return if(minutes>=60)"${minutes/60}h ${minutes%60}m" else if(minutes>0)"${minutes}m" else "${ms/1000}s"
}
@Composable
internal fun InsightsContent(accountRevision:Long,period:InsightPeriod,onPeriod:(InsightPeriod)->Unit,onClear:()->Unit,asPage:Boolean=false) {
    val context=LocalContext.current
    val store=remember(context){InsightsStore.get(context)}
    var data by remember(period,accountRevision){mutableStateOf<InsightSummary?>(null)}
    var failed by remember(period,accountRevision){mutableStateOf(false)}
    LaunchedEffect(period,accountRevision) {
        while(true) {
            val result=withContext(Dispatchers.IO){runCatching{store.read(playbackScope(context),period)}}
            data=result.getOrNull();failed=result.isFailure
            delay(5000)
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=if(asPage)0.dp else 20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(!asPage)Headline(stringResource(R.string.ui_vesper_insights),30)
        Text(stringResource(R.string.ui_your_listening_on_this_device),color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            InsightPeriod.entries.forEach { p ->
                GlassChoiceChip(selected=p==period,onClick={onPeriod(p)},label={Text(uiText(p.label))},modifier=Modifier.weight(1f))
            }
        }
        val stats=data
        if(stats==null) {
            if(failed)Text(stringResource(R.string.ui_couldn_t_load_listening_statistics),color=Muted)
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Column(Modifier.fillMaxWidth().glass(22).padding(16.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    InsightMetric(stringResource(R.string.ui_time_listened),duration(stats.ms),Modifier.weight(1f))
                    InsightMetric(stringResource(R.string.ui_qualified_plays),stats.plays.toString(),Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    InsightMetric(stringResource(R.string.ui_unique_songs),stats.unique.toString(),Modifier.weight(1f))
                    InsightMetric(stringResource(R.string.ui_active_days),stats.days.count{it.ms>0}.toString(),Modifier.weight(1f))
                }
            }
            Text(stringResource(R.string.ui_listening_activity),color=Ink,fontSize=18.sp,fontWeight=FontWeight.Medium)
            val size=when(period){InsightPeriod.WEEK->1;InsightPeriod.MONTH->5;InsightPeriod.YEAR->31}
            val bins=stats.days.chunked(size).map { chunk -> chunk.first().date to chunk.sumOf{it.ms} }
            val peak=bins.maxOfOrNull{it.second}?.coerceAtLeast(1)?:1L
            Row(Modifier.fillMaxWidth().height(128.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.Bottom) {
                bins.forEachIndexed { i,(day,ms) ->
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Bottom) {
                        Box(Modifier.fillMaxWidth().height(100.dp),contentAlignment=Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth(.75f).height((100f*ms/peak).coerceIn(2f,100f).dp)
                                .clip(RoundedCornerShape(5.dp)).background(if(ms>0)Accent else Ink.copy(alpha=.12f)))
                        }
                        Text(if(period==InsightPeriod.YEAR)day.format(DateTimeFormatter.ofPattern("MMM")).take(1) else day.dayOfMonth.toString(),
                            color=Muted,fontSize=10.sp,maxLines=1)
                    }
                }
            }
            Text(if(period==InsightPeriod.WEEK)stringResource(R.string.ui_daily_listening_time) else if(period==InsightPeriod.MONTH)stringResource(R.string.ui_5_day_groups) else stringResource(R.string.ui_31_day_groups),
                color=Muted,fontSize=11.sp)
            Text(stringResource(R.string.ui_music_sources),color=Ink,fontSize=18.sp,fontWeight=FontWeight.Medium)
            val online=if(stats.ms>0)stats.onlineMs.toFloat()/stats.ms else 0f
            Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(8.dp)).background(Ink.copy(alpha=.15f))) {
                Box(Modifier.fillMaxWidth(online.coerceIn(0f,1f)).fillMaxHeight().background(Accent))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(stringResource(R.string.ui_online)+duration(stats.onlineMs),color=Accent,fontSize=12.sp)
                Text(stringResource(R.string.ui_on_device_bcb11ad89)+duration(stats.ms-stats.onlineMs),color=Muted,fontSize=12.sp)
            }
            if(stats.ms==0L)Text(stringResource(R.string.ui_play_some_music_to_start_building_your_insights),color=Muted,fontSize=14.sp)
            else {
                InsightRanking(stringResource(R.string.ui_top_songs),stats.tracks)
                InsightRanking(stringResource(R.string.ui_top_artists),stats.artists)
                InsightRanking(stringResource(R.string.ui_top_albums),stats.albums)
            }
            Text(stringResource(R.string.ui_ranks_by_time_listened_a_play_counts_after_10_seconds_of_activ),color=Muted,fontSize=12.sp)
        }
        GlassActionButton(onClick=onClear,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_clear_insights),color=Accent)}
    }
}
@Composable private fun InsightMetric(label:String,value:String,modifier:Modifier) {
    Column(modifier) {
        Text(label,color=Muted,fontSize=12.sp)
        Text(value,color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
    }
}
@Composable private fun InsightRanking(title:String,items:List<InsightRank>) {
    Text(title,color=Ink,fontSize=18.sp,fontWeight=FontWeight.Medium)
    if(items.isEmpty())Text(stringResource(R.string.ui_no_matching_metadata_yet),color=Muted,fontSize=12.sp)
    items.take(10).forEachIndexed { i,item ->
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Text((i+1).toString(),color=Muted,fontSize=13.sp,modifier=Modifier.width(22.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name,color=Ink,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=15.sp)
                if(item.detail.isNotBlank())Text(item.detail,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=12.sp)
            }
            Text(duration(item.ms),color=Accent,fontSize=12.sp)
        }
    }
}
