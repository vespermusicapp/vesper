package `in`.nishantapps.vesper.ui.library

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.local.*
import `in`.nishantapps.vesper.ui.components.*

@Composable
internal fun DeviceMusicControls(m:RoomModel) {
    val context=LocalContext.current
    var denied by remember{mutableStateOf(false)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        denied=!granted
        if(granted)m.setDeviceIndexEnabled(true) else m.refreshDeviceMusicAccess()
    }
    fun enable() {
        if(hasDeviceMusicPermission(context))m.setDeviceIndexEnabled(true)
        else permission.launch(deviceMusicPermission())
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(stringResource(R.string.ui_automatic_music_scan),color=Ink,fontSize=15.sp)
                Text(when{
                    !m.deviceIndexEnabled->stringResource(R.string.ui_find_music_already_on_your_device)
                    !m.deviceIndexPermission->stringResource(R.string.ui_audio_access_required)
                    m.deviceIndexBusy->stringResource(R.string.ui_scanning_device_music)
                    m.deviceIndexError->stringResource(R.string.ui_could_not_refresh_music_try_again)
                    m.deviceIndexLimited->stringResource(R.string.ui_value_discovered_scan_limit_reached , (m.indexedMusicCount).toString())
                    else->stringResource(R.string.ui_value_discovered , (m.indexedMusicCount).toString())
                },color=Muted,fontSize=12.sp)
            }
            Switch(checked=m.deviceIndexEnabled,onCheckedChange={enabled->
                if(enabled)enable() else m.setDeviceIndexEnabled(false)
            })
        }
        if(m.deviceIndexEnabled && !m.deviceIndexPermission) {
            GlassActionButton(onClick={enable()},modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_allow_music_access))}
        } else if(m.deviceIndexEnabled && m.deviceIndexPermission) {
            GlassActionButton(onClick={m.refreshDeviceMusicAccess()},
                enabled=!m.deviceIndexBusy,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_scan_now))}
        }
        if(denied && !m.deviceIndexPermission) {
            Text(stringResource(R.string.ui_manual_imports_still_work_without_automatic_scanning),color=Muted,fontSize=12.sp)
            GlassActionButton(onClick={
                runCatching{context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package",context.packageName,null)))}
            },modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_app_permissions))}
        }
        if(m.deviceIndexBusy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
    }
}
