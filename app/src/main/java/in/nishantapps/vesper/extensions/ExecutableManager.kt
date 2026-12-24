package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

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
            catch(e:Exception) { error=appText(R.string.ui_extension_operation_failed_check_package_format_size_and_dupli) }
            finally { busy=false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) task { pending=ExecutableStore.preview(context,uri) }
    }
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.ui_executable_extensions),color=Ink,fontWeight=FontWeight.Bold,fontSize=20.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassActionButton({ picker.launch(arrayOf("*/*")) },Modifier.weight(1f),enabled=!busy && pending==null) { Text(stringResource(R.string.ui_import_vext)) }
            GlassActionButton({ task { pending=ExecutableStore.example(context) } },Modifier.weight(1f),enabled=!busy && pending==null) { Text(stringResource(R.string.ui_try_player)) }
        }
        if (items.none { it.manifest.id == "vesper.theme.petal" }) {
            GlassActionButton({ task { pending=ExecutableStore.petal(context) } },Modifier.fillMaxWidth(),enabled=!busy && pending==null) { Text(stringResource(R.string.ui_try_petal_theme)) }
        }
        pending?.let { ext ->
            Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(ext.manifest.name+stringResource(R.string.ui_symbol)+ext.manifest.version,color=Ink,fontWeight=FontWeight.Bold)
                Text(stringResource(R.string.ui_replaces)+ext.manifest.screens.joinToString(),color=Muted)
                ext.manifest.permissions.forEach { Text(executablePermissions.getValue(it),color=Muted,fontSize=13.sp) }
                Text(stringResource(R.string.ui_unsigned_package_install_only_from_a_developer_you_trust_insta),color=Muted,fontSize=12.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    GlassActionButton({pending=null},Modifier.weight(1f),enabled=!busy){Text(stringResource(R.string.ui_cancel))}
                    GlassActionButton({task { ExecutableStore.install(context,ext); pending=null }},Modifier.weight(1f),enabled=!busy){Text(stringResource(R.string.ui_install))}
                }
            }
        }
        error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        items.forEach { ext -> key(ext.manifest.id) {
            Column(Modifier.fillMaxWidth().glass(20).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(ext.manifest.name,color=Ink,fontWeight=FontWeight.Medium)
                        Text(ext.manifest.screens.joinToString()+stringResource(R.string.ui_symbol)+ext.manifest.version,color=Muted,fontSize=12.sp)
                    }
                    Switch(checked=ext.enabled,onCheckedChange={value-> task { ExecutableStore.enable(context,ext.manifest.id,value) } },enabled=!busy)
                }
                GlassActionButton({task { ExecutableStore.remove(context,ext.manifest.id) }},Modifier.fillMaxWidth(),enabled=!busy){Text(stringResource(R.string.ui_remove))}
            }
        } }
        if(items.any { it.enabled }) GlassActionButton({task { ExecutableStore.disableAll(context) }},Modifier.fillMaxWidth(),enabled=!busy) { Text(stringResource(R.string.ui_disable_executable_extensions)) }
    }
}
