package `in`.nishantapps.vesper.ui.library

import `in`.nishantapps.vesper.ui.localization.appText

import `in`.nishantapps.vesper.ui.localization.uiText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.downloads.*
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Dedicated Downloads section: storage, queue control, quality, automation and saved copies. */
@Composable
internal fun DownloadsManagerContent(m:RoomModel,onDownloadAudio:()->Unit,onClose:(()->Unit)?=null,asPage:Boolean=false) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=if(asPage)0.dp else 20.dp)
        .padding(bottom=26.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if(!asPage)Headline(stringResource(R.string.ui_downloads),30)
                Text(downloadHeadline(m),color=Muted,fontSize=12.sp)
            }
            if(onClose!=null)GlassIcon(RecordIcons.Close,stringResource(R.string.ui_close_downloads),onClick=onClose)
        }
        DownloadStorageCard(m)
        DownloadQueueControls(m)
        DownloadQualityPicker(m)
        DownloadAutomation(m)
        val tasks=m.downloadTasks
        if(tasks.isEmpty()) {
            Row(Modifier.fillMaxWidth().glass(18).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(RecordIcons.Download,null,Modifier.size(22.dp),tint=Muted)
                Text(stringResource(R.string.ui_nothing_in_the_queue_download_a_song_album_or_playlist_and_it),
                    Modifier.padding(start=12.dp),color=Muted,fontSize=13.sp)
            }
        } else {
            val active=m.downloadActiveIds
            val ordered=tasks.sortedWith(compareBy<DownloadTask>{it.state(active)!=DownloadState.ACTIVE}
                .thenBy{it.state(active)!=DownloadState.PAUSED && it.state(active)!=DownloadState.WAITING}
                .thenBy{it.state(active)!=DownloadState.FAILED}
                .thenBy{it.state(active)!=DownloadState.QUEUED})
            ordered.forEach { task ->
                DownloadTaskRow(m,task,m.downloadProgressById[task.id])
            }
            if(m.downloadFailedCount>0) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    GlassActionButton(onClick={m.retryAllDownloads()}){Text(stringResource(R.string.ui_retry_all))}
                    GlassActionButton(onClick={m.clearFailedDownloads()}){Text(stringResource(R.string.ui_clear_failed))}
                }
            }
        }
        DownloadSavedCopies(m)
        GlassActionButton(onClick=onDownloadAudio,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_download_a_link))}
    }
}

/** One line of queue state, so paused and failed work is visible without scrolling. */
private fun downloadHeadline(m:RoomModel):String {
    val parts=buildList {
        if(m.downloadActiveCount>0)add(m.downloadActiveCount.toString()+" downloading")
        if(m.downloadQueuedCount>0)add(m.downloadQueuedCount.toString()+" queued")
        if(m.downloadPausedCount>0)add(m.downloadPausedCount.toString()+" paused")
        if(m.downloadFailedCount>0)add(m.downloadFailedCount.toString()+" failed")
    }
    return if(parts.isEmpty())"Offline copies, queue and storage" else parts.joinToString(" · ")
}

@Composable
internal fun DownloadStorageCard(m:RoomModel) {
    val storage=m.downloadStorage
    Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_storage),Modifier.weight(1f),color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
            Text(formatBytes(storage.total),color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
        }
        if(storage.total>0) {
            Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(7.dp))
                .background(Ink.copy(alpha=.10f))) {
                val parts=listOf(storage.audioBytes to Accent,storage.coverBytes+storage.lyricBytes to Accent.copy(alpha=.55f),
                    storage.partialBytes to Muted)
                parts.filter{it.first>0}.forEach { (bytes,color) ->
                    Box(Modifier.weight((bytes.toFloat()/storage.total).coerceAtLeast(.001f)).fillMaxHeight()
                        .background(color))
                }
            }
            Text(storage.summary(),color=Muted,fontSize=11.sp,lineHeight=15.sp)
        } else {
            Text(stringResource(R.string.ui_downloads_artwork_and_lyrics_are_stored_privately_on_this_devi),
                color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(m.managedCopyRecords.size.toString()+stringResource(R.string.ui_saved_copies),Modifier.weight(1f),color=Muted,fontSize=12.sp)
            GlassActionButton(onClick={m.verifyDownloads()}){Text(stringResource(R.string.ui_verify))}
        }
        if(m.damagedDownloads.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_value_file_s_need_attention , (m.damagedDownloads.size).toString()),Modifier.weight(1f),
                    color=Accent,fontSize=12.sp)
                GlassActionButton(onClick={m.removeDamagedDownloads()}){Text(stringResource(R.string.ui_remove_damaged))}
            }
        }
    }
}

@Composable
private fun DownloadQueueControls(m:RoomModel) {
    val anyTasks=m.downloadTasks.isNotEmpty()
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        val allPaused=m.downloadsPausedAll
        GlassActionButton(modifier=Modifier.weight(1f),enabled=anyTasks,onClick={
            if(allPaused)m.resumeAllDownloads() else m.pauseAllDownloads()
        }) { Text(if(allPaused)stringResource(R.string.ui_resume_all) else stringResource(R.string.ui_pause_all)) }
        GlassActionButton(modifier=Modifier.weight(1f),enabled=anyTasks,onClick={m.clearDownloadQueue()}){
            Text(stringResource(R.string.ui_clear_queue))
        }
    }
}

@Composable
internal fun DownloadQualityPicker(m:RoomModel) {
    Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.ui_download_quality),color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            DownloadQuality.entries.forEach { quality ->
                FilterChip(selected=m.downloadQuality==quality,onClick={m.setDownloadQuality(quality)},
                    label={Text(uiText(quality.label))},
                    trailingIcon={Text(stringResource(R.string.ui_valuek , (quality.targetKbps).toString()),color=Muted,fontSize=10.sp)})
            }
        }
        Text(uiText(m.downloadQuality.detail)+stringResource(R.string.ui_used_for_new_downloads_saved_files_keep_their_original_quality),
            color=Muted,fontSize=11.sp,lineHeight=15.sp)
    }
}

@Composable
private fun DownloadAutomation(m:RoomModel) {
    Column(Modifier.fillMaxWidth().glass(20)) {
        DownloadToggle(stringResource(R.string.ui_download_liked_songs),stringResource(R.string.ui_save_a_copy_whenever_you_like_a_song),m.autoDownloadLiked,
            m::setAutoDownloadLiked)
        HorizontalDivider(Modifier.padding(horizontal=14.dp),color=Ink.copy(alpha=.08f))
        DownloadToggle(stringResource(R.string.ui_smart_downloads),stringResource(R.string.ui_save_the_songs_you_replay_most),m.smartDownloadsEnabled,
            m::setSmartDownloadsEnabled)
        if(m.smartDownloadsEnabled) {
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=10.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_songs_to_keep),Modifier.weight(1f),color=Ink,fontSize=14.sp)
                GlassActionButton(enabled=m.smartDownloadLimit>3,
                    onClick={m.setSmartDownloadLimit(m.smartDownloadLimit-1)}){Text(stringResource(R.string.ui_symbol_021441a02))}
                Text(m.smartDownloadLimit.toString(),Modifier.padding(horizontal=10.dp),color=Ink,fontSize=14.sp)
                GlassActionButton(enabled=m.smartDownloadLimit<50,
                    onClick={m.setSmartDownloadLimit(m.smartDownloadLimit+1)}){Text("+")}
            }
            val candidates=remember(m.listeningHistory,m.smartDownloadLimit){m.smartDownloadCandidates()}
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp).padding(bottom=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(if(candidates.isEmpty())stringResource(R.string.ui_play_a_few_songs_twice_to_build_a_profile)
                    else candidates.size.toString()+stringResource(R.string.ui_suggestions_ready),Modifier.weight(1f),
                    color=Muted,fontSize=12.sp)
                GlassActionButton(enabled=candidates.isNotEmpty(),onClick={m.runSmartDownloads()}){
                    Text(stringResource(R.string.ui_download_now))
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal=14.dp),color=Ink.copy(alpha=.08f))
        DownloadToggle(stringResource(R.string.ui_wi_fi_only),stringResource(R.string.ui_wait_for_an_unmetered_connection),m.downloadWifiOnly,m::setDownloadWifiOnly)
    }
}

@Composable
private fun DownloadToggle(title:String,subtitle:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
            Text(subtitle,color=Muted,fontSize=11.sp,lineHeight=15.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange)
    }
}

@Composable
internal fun DownloadTaskRow(m:RoomModel,task:DownloadTask,progress:DownloadProgress?) {
    val state=task.state(m.downloadActiveIds)
    val fraction=progress?.fraction
    Column(Modifier.fillMaxWidth().glass(18).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(Accent.copy(alpha=.14f)),
                contentAlignment=Alignment.Center) {
                Icon(when(state){
                    DownloadState.ACTIVE->RecordIcons.Download
                    DownloadState.PAUSED,DownloadState.WAITING->RecordIcons.Pause
                    DownloadState.FAILED->RecordIcons.Info
                    DownloadState.COMPLETED->RecordIcons.Done
                    else->RecordIcons.Queue
                },null,Modifier.size(19.dp),tint=if(state==DownloadState.FAILED)Accent else Ink)
            }
            Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                Text(task.title,color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1,
                    overflow=TextOverflow.Ellipsis)
                val detail=buildString {
                    append(`in`.nishantapps.vesper.ui.localization.uiStringId(state.label)?.let{appText(it)} ?: state.label)
                    task.collectionTitle?.takeIf{it.isNotBlank()}?.let{append(" · ").append(it)}
                    append(" · ").append(`in`.nishantapps.vesper.ui.localization.uiStringId(task.quality.label)?.let{appText(it)} ?: task.quality.label)
                }
                Text(detail,color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                task.error?.let{Text(it,color=Accent,fontSize=11.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}
            }
            when(state) {
                DownloadState.ACTIVE,DownloadState.QUEUED,DownloadState.PAUSED,DownloadState.WAITING ->
                    GlassIcon(RecordIcons.Close,stringResource(R.string.ui_cancel_download),size=34){m.cancelQueuedDownload(task.id)}
                DownloadState.FAILED -> GlassIcon(RecordIcons.Close,stringResource(R.string.ui_remove_failed_download),size=34){
                    m.cancelQueuedDownload(task.id)
                }
                else -> Unit
            }
        }
        if(state==DownloadState.ACTIVE || state==DownloadState.PAUSED) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                .background(Ink.copy(alpha=.12f))) {
                Box(Modifier.fillMaxWidth(fraction ?: 0f).fillMaxHeight().background(Accent))
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                val stats=buildString {
                    progress?.bytes?.takeIf{it>0}?.let{append(formatBytes(it))}
                    progress?.total?.let{append(" / ").append(formatBytes(it))}
                    progress?.percent?.let{append(" · ").append(it).append("%")}
                    progress?.speedLabel()?.takeIf{it.isNotBlank()}?.let{append(" · ").append(it)}
                }
                Text(stats.ifBlank{task.sizeLabel()},Modifier.weight(1f),color=Muted,fontSize=11.sp)
                if(state==DownloadState.ACTIVE)GlassActionButton(onClick={m.pauseDownload(task.id)}){Text(stringResource(R.string.ui_pause))}
                else GlassActionButton(onClick={m.resumeDownload(task.id)}){Text(stringResource(R.string.ui_resume))}
            }
        }
        if(state==DownloadState.FAILED) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                GlassActionButton(onClick={m.retryFailedDownload(task.id)}){Text(stringResource(R.string.ui_retry))}
                GlassActionButton(onClick={m.cancelQueuedDownload(task.id)}){Text(stringResource(R.string.ui_remove))}
            }
        }
        if(state==DownloadState.QUEUED) {
            GlassActionButton(onClick={m.moveDownloadToFront(task.id)}){Text(stringResource(R.string.ui_download_next))}
        }
    }
}

@Composable
private fun DownloadSavedCopies(m:RoomModel) {
    val records=m.downloadedRecords
    if(records.isEmpty())return
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.ui_saved_songs_value , (records.size).toString()),color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
        records.take(40).forEach { record ->
            val track=record.tracks.firstOrNull() ?: return@forEach
            val profile=m.qualityProfileFor(track)
            Row(Modifier.fillMaxWidth().glass(16).padding(horizontal=10.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Cover(record,Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                    Text(record.title,color=Ink,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(record.artist,color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        profile?.let{QualityBadges(it,onClick={m.openQualityDetails(track,it)})}
                    }
                }
                Text(formatBytes(m.downloadSizeBytes(record.id)),color=Muted,fontSize=11.sp)
                GlassIcon(RecordIcons.Close,stringResource(R.string.ui_remove_download),size=32){m.removeSongDownload(record)}
            }
        }
        if(records.size>40)Text(stringResource(R.string.ui_showing_40_of_value_use_the_library_list_for_the_rest , (records.size).toString()),
            color=Muted,fontSize=11.sp)
    }
}
