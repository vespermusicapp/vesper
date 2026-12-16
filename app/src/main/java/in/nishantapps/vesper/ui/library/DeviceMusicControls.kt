package `in`.nishantapps.vesper.ui.library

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
                Text("Automatic music scan",color=Ink,fontSize=15.sp)
                Text(when{
                    !m.deviceIndexEnabled->"Find music already on your device"
                    !m.deviceIndexPermission->"Audio access required"
                    m.deviceIndexBusy->"Scanning device music…"
                    m.deviceIndexError->"Could not refresh music. Try again."
                    m.deviceIndexLimited->"${m.indexedMusicCount} discovered · scan limit reached"
                    else->"${m.indexedMusicCount} discovered"
                },color=Muted,fontSize=12.sp)
            }
            Switch(checked=m.deviceIndexEnabled,onCheckedChange={enabled->
                if(enabled)enable() else m.setDeviceIndexEnabled(false)
            })
        }
        if(m.deviceIndexEnabled && !m.deviceIndexPermission) {
            GlassActionButton(onClick={enable()},modifier=Modifier.fillMaxWidth()){Text("Allow music access")}
        } else if(m.deviceIndexEnabled && m.deviceIndexPermission) {
            GlassActionButton(onClick={m.refreshDeviceMusicAccess()},
                enabled=!m.deviceIndexBusy,modifier=Modifier.fillMaxWidth()){Text("Scan now")}
        }
        if(denied && !m.deviceIndexPermission) {
            Text("Manual imports still work without automatic scanning.",color=Muted,fontSize=12.sp)
            GlassActionButton(onClick={
                runCatching{context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package",context.packageName,null)))}
            },modifier=Modifier.fillMaxWidth()){Text("App permissions")}
        }
        if(m.deviceIndexBusy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
    }
}
