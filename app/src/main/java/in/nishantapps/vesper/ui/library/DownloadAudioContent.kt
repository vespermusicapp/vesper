package `in`.nishantapps.vesper.ui.library

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.theme.LocalAppFont


import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.downloads.*
import `in`.nishantapps.vesper.ui.components.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DownloadAudioContent(m:RoomModel,onDone:()->Unit) {
    var url by remember{mutableStateOf("")}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Headline(stringResource(R.string.ui_download_audio),28)
        Text(stringResource(R.string.ui_paste_a_direct_https_audio_file_link_or_an_m3u8_playlist_for_m),
            color=Muted,fontSize=13.sp,lineHeight=19.sp)
        BasicTextField(value=url,onValueChange={url=it;m.clearDownloadError()},singleLine=true,
            textStyle=TextStyle(fontFamily=LocalAppFont.current,color=Ink,fontSize=15.sp),cursorBrush=SolidColor(Accent),
            modifier=Modifier.fillMaxWidth().glass(20).padding(16.dp),
            decorationBox={field->Box{if(url.isBlank())Text(stringResource(R.string.ui_https_audio_mp3_or_index_m3u8),color=Muted,fontSize=15.sp);field()}})
        if(url.isNotBlank())Primary(stringResource(R.string.ui_download),RecordIcons.Download,Modifier.fillMaxWidth()){m.downloadAudio(url)}
        DownloadQualityPicker(m)
        val active=m.downloadTasks.filter{it.error==null}
        if(active.isNotEmpty()) {
            Text(stringResource(R.string.ui_queue_value , (active.size).toString()),color=Muted,fontSize=13.sp)
            val currentId=m.downloadProgress?.taskId
            active.take(6).forEach { task -> DownloadTaskRow(m,task,m.downloadProgressById[task.id] ?: if(task.id==currentId)m.downloadProgress else null) }
        }
        if(m.downloadFailedCount>0) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_value_failed , (m.downloadFailedCount).toString()),Modifier.weight(1f),color=Muted,fontSize=13.sp)
                GlassActionButton(onClick={m.retryAllDownloads()}){Text(stringResource(R.string.ui_retry_all))}
            }
        }
        m.downloadError?.let{Text(it,color=Accent,fontSize=13.sp)}
        DownloadStorageCard(m)
        Primary(stringResource(R.string.ui_done),RecordIcons.Done,Modifier.fillMaxWidth(),onClick=onDone)
    }
}

