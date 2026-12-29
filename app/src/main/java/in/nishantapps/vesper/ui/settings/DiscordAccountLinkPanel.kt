package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.integration.discord.*
import `in`.nishantapps.vesper.playback.insights.InsightsStore
import `in`.nishantapps.vesper.playback.insights.InsightPeriod
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DiscordAccountLinkPanel(m:RoomModel,online:Boolean) {
    val context=LocalContext.current
    val account by DiscordAccountOAuth.state.collectAsState()
    val busy=account.status in setOf(DiscordAccountStatus.AUTHORIZING,DiscordAccountStatus.CONNECTING)
    val connected=account.status==DiscordAccountStatus.CONNECTED
    LaunchedEffect(online){if(online)DiscordAccountOAuth.restore(context.applicationContext)}
    val avatar by produceState<ImageBitmap?>(null,account.avatar,online,connected) {
        value=null
        if(online && connected)value=withContext(Dispatchers.IO){loadDiscordAvatar(account.avatar)?.asImageBitmap()}
    }
    val status=when {
        !online -> R.string.ui_discord_offline
        account.status==DiscordAccountStatus.AUTHORIZING -> R.string.ui_discord_authorizing
        account.status==DiscordAccountStatus.CONNECTING -> R.string.ui_discord_connecting
        account.status==DiscordAccountStatus.CONNECTED -> R.string.ui_discord_connected
        account.status==DiscordAccountStatus.ERROR -> R.string.ui_discord_connection_failed
        else -> R.string.ui_not_connected
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            DiscordServiceLogo()
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text(stringResource(R.string.ui_integration_discord),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
                Text(if(online && connected && account.username.isNotBlank())"@${account.username}" else stringResource(status),color=if(online && connected)Accent else Muted,fontSize=12.sp)
            }
            avatar?.let{Image(it,null,Modifier.size(40.dp).clip(CircleShape),contentScale=ContentScale.Crop)}
        }
        if(online && !connected && !busy)GlassActionButton(onClick={DiscordAccountOAuth.connect(context)},modifier=Modifier.fillMaxWidth()){
            Text(stringResource(R.string.ui_discord_connect))
        }
        if(!busy && (connected || account.saved))TextButton(onClick={DiscordAccountOAuth.disconnect(context.applicationContext)}) {
            Text(stringResource(R.string.ui_discord_disconnect),color=Accent)
        }
        if(account.status==DiscordAccountStatus.AUTHORIZING)TextButton(onClick={DiscordAccountOAuth.cancelAuthorization(context.applicationContext)}) {
            Text(stringResource(R.string.ui_cancel),color=Accent)
        }
        if(DiscordAccountConfig.LINKED_ROLES_ENABLED) {
            val stats by produceState<DiscordListeningStats?>(null,m.youtubeAccountRevision,account.status) {
                value=withContext(Dispatchers.IO) {
                    runCatching {
                        val data=InsightsStore.get(context).read(playbackScope(context),InsightPeriod.MONTH)
                        DiscordListeningStats(data.ms/60_000L,data.plays,data.unique,data.days.count{it.ms>0})
                    }.getOrNull()
                }
            }
            if(account.roleConnected)Text(stringResource(R.string.ui_discord_disconnect_role_note),Modifier.padding(horizontal=10.dp),color=Muted,fontSize=11.sp)
            Text(stringResource(R.string.ui_discord_linked_roles),Modifier.padding(horizontal=10.dp),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
            Text(stringResource(R.string.ui_discord_linked_roles_about),Modifier.padding(horizontal=10.dp),color=Muted,fontSize=12.sp)
            val current=stats
            if(current!=null) {
                Column(Modifier.fillMaxWidth().padding(horizontal=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    RoleStat(stringResource(R.string.ui_discord_stats_minutes),current.minutes.toString())
                    RoleStat(stringResource(R.string.ui_qualified_plays),current.plays.toString())
                    RoleStat(stringResource(R.string.ui_unique_songs),current.unique.toString())
                    RoleStat(stringResource(R.string.ui_active_days),current.activeDays.toString())
                }
            } else Text(stringResource(R.string.ui_discord_stats_unavailable),color=Muted,fontSize=12.sp,modifier=Modifier.padding(horizontal=10.dp))
            if(account.roleConnected)Text(stringResource(R.string.ui_discord_role_data_shared),color=Accent,fontSize=12.sp,modifier=Modifier.padding(horizontal=10.dp))
            if(account.roleError)Text(stringResource(R.string.ui_discord_role_update_failed),color=Muted,fontSize=12.sp,modifier=Modifier.padding(horizontal=10.dp))
            if(online && connected && !busy && current!=null)GlassActionButton(onClick={DiscordAccountOAuth.connect(context,current)},modifier=Modifier.fillMaxWidth()) {
                Text(stringResource(if(account.roleConnected)R.string.ui_discord_update_stats else R.string.ui_discord_share_stats))
            }
            if(online && connected && !busy && account.roleConnected)TextButton(onClick={DiscordAccountOAuth.removeRole()}) {
                Text(stringResource(R.string.ui_discord_remove_role_data),color=Accent)
            }
        }
    }
}

@Composable
private fun RoleStat(title:String,value:String) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),color=Muted,fontSize=13.sp)
        Text(value,color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium)
    }
}
