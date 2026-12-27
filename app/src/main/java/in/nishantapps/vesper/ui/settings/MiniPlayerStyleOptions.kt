package `in`.nishantapps.vesper.ui.settings

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.localization.uiText


import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.navigation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MiniPlayerStyleOptions(m:RoomModel,asPage:Boolean=false,onDone:()->Unit) {
    val current=m.currentRecord
    val track=current?.tracks?.getOrNull(m.trackIndex)
    val artwork=if(current!=null && track!=null)current.forQueueTrack(track) else null
    val title=track?.title ?: "Now playing"
    val artist=track?.artist ?: artwork?.artist ?: "Artist"
    var draft by remember{mutableStateOf(m.miniPlayerStyle)}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=if(asPage)0.dp else 20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(!asPage)Headline(stringResource(R.string.ui_mini_player_style),28)
        Text(stringResource(R.string.ui_choose_the_floating_player_above_navigation_tap_it_to_open_the),color=Muted,fontSize=13.sp)
        MiniPlayerStyle.entries.forEach { style ->
            val chosen=draft==style
            Column(Modifier.fillMaxWidth()
                .clickable(role=Role.RadioButton){draft=style}.semantics{selected=chosen}.padding(vertical=4.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(style.label,Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.Medium,color=if(chosen)Accent else Ink)
                    if(chosen)Icon(RecordIcons.Done,stringResource(R.string.ui_selected),Modifier.size(20.dp),tint=Accent)
                }
                MiniPlayerSurface(style,artwork,title,artist,m.playing || m.buffering,
                    if(track!=null)(m.position.toFloat()/m.duration.coerceAtLeast(1L)).coerceIn(0f,1f) else .42f)
                Text(style.description,color=Muted,fontSize=12.sp)
            }
        }
        GlassActionButton(onClick={m.updateMiniPlayerStyle(draft);onDone()},modifier=Modifier.fillMaxWidth()) {
            Icon(RecordIcons.Done,null,Modifier.size(20.dp),tint=Accent)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ui_apply_style),color=Accent,fontWeight=FontWeight.Medium)
        }
    }
}
