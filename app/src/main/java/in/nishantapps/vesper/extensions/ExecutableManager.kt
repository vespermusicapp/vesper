package `in`.nishantapps.vesper.extensions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.glass
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Muted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ExecutableManagerContent() {
    val context = LocalContext.current.applicationContext
    val items = rememberExecutableExtensions()
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<ExecutableExtension?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy=true; error=null
        scope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) { error="Extension operation failed. Check package format, size and duplicate IDs." }
            finally { busy=false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) task { pending=ExecutableStore.preview(context,uri) }
    }
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("Executable extensions",color=Ink,fontWeight=FontWeight.Bold,fontSize=20.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassActionButton({ picker.launch(arrayOf("*/*")) },Modifier.weight(1f),enabled=!busy && pending==null) { Text("Import .vext") }
            GlassActionButton({ task { pending=ExecutableStore.example(context) } },Modifier.weight(1f),enabled=!busy && pending==null) { Text("Try player") }
        }
        if (items.none { it.manifest.id == "vesper.theme.petal" }) {
            GlassActionButton({ task { pending=ExecutableStore.petal(context) } },Modifier.fillMaxWidth(),enabled=!busy && pending==null) { Text("Try Petal theme") }
        }
        pending?.let { ext ->
            Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(ext.manifest.name+" · "+ext.manifest.version,color=Ink,fontWeight=FontWeight.Bold)
                Text("Replaces: "+ext.manifest.screens.joinToString(),color=Muted)
                ext.manifest.permissions.forEach { Text(executablePermissions.getValue(it),color=Muted,fontSize=13.sp) }
                Text("Unsigned package. Install only from a developer you trust. Installed disabled.",color=Muted,fontSize=12.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    GlassActionButton({pending=null},Modifier.weight(1f),enabled=!busy){Text("Cancel")}
                    GlassActionButton({task { ExecutableStore.install(context,ext); pending=null }},Modifier.weight(1f),enabled=!busy){Text("Install")}
                }
            }
        }
        error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        items.forEach { ext -> key(ext.manifest.id) {
            Column(Modifier.fillMaxWidth().glass(20).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(ext.manifest.name,color=Ink,fontWeight=FontWeight.Medium)
                        Text(ext.manifest.screens.joinToString()+" · "+ext.manifest.version,color=Muted,fontSize=12.sp)
                    }
                    Switch(checked=ext.enabled,onCheckedChange={value-> task { ExecutableStore.enable(context,ext.manifest.id,value) } },enabled=!busy)
                }
                GlassActionButton({task { ExecutableStore.remove(context,ext.manifest.id) }},Modifier.fillMaxWidth(),enabled=!busy){Text("Remove")}
            }
        } }
        if(items.any { it.enabled }) GlassActionButton({task { ExecutableStore.disableAll(context) }},Modifier.fillMaxWidth(),enabled=!busy) { Text("Disable executable extensions") }
    }
}
