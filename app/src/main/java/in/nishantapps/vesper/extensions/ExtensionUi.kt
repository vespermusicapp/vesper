package `in`.nishantapps.vesper.extensions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.model.Screen
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun rememberExtensions():List<InstalledExtension> {
    val context=LocalContext.current.applicationContext
    LaunchedEffect(context){ExtensionStore.initialize(context)}
    val items by ExtensionStore.items.collectAsState()
    return items
}

@Composable
internal fun ExtensionCardContent(extension:InstalledExtension,card:ExtensionCard,m:RoomModel,modifier:Modifier=Modifier) {
    Column(modifier.fillMaxWidth().glass(22).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Extension · "+extension.spec.name,color=Muted,fontSize=11.sp)
        Text(card.title,color=Ink,fontSize=19.sp,fontWeight=FontWeight.Medium)
        for(component in card.components) {
            when(component) {
                is ExtensionComponent.Text->Text(component.text,color=Muted,fontSize=14.sp)
                is ExtensionComponent.Divider->HorizontalDivider(color=Ink.copy(alpha=.12f))
                is ExtensionComponent.Button->GlassActionButton(onClick={
                    // Only user-initiated navigation to known screens.
                    m.navigate(when(component.action) {
                        ExtensionAction.HOME->Screen.HOME
                        ExtensionAction.SEARCH->Screen.SEARCH
                        ExtensionAction.LIBRARY->Screen.LIBRARY
                    })
                },modifier=Modifier.fillMaxWidth()){Text(component.label)}
            }
        }
    }
}

@Composable
internal fun ExtensionManagerContent() {
    val context=LocalContext.current.applicationContext
    val items=rememberExtensions()
    val scope=rememberCoroutineScope()
    var pending by remember{mutableStateOf<InstalledExtension?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var runtimeStatus by remember{mutableStateOf<String?>(null)}
    fun run(action:suspend ()->Unit) {
        if(busy)return
        busy=true;error=null
        scope.launch{
            try { action() }
            catch(e:CancellationException){throw e}
            catch(e:IllegalArgumentException){error="Extension rejected. Check the supported format, IDs and size, or remove an existing version."}
            catch(e:Exception){error="Couldn't read or save the extension."}
            finally {busy=false}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)run{pending=ExtensionStore.preview(context,uri)}
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Headline("Extensions",30)
        UiPackControls()
        ExecutableManagerContent()
        if (`in`.nishantapps.vesper.BuildConfig.DEBUG) {
            GlassActionButton({ run {
                runtimeStatus = "Testing JavaScript engine…"
                runtimeStatus = try {
                    if (!ExtensionRuntime.isSupported()) "JavaScript sandbox unavailable on this device."
                    else if (ExtensionRuntime.smokeTest(context)) "JavaScript engine test passed."
                    else "JavaScript engine returned an unexpected result."
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { "JavaScript engine test failed: " + e.javaClass.simpleName }
            } }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Test JavaScript engine") }
            runtimeStatus?.let { Text(it, color = Muted, fontSize = 13.sp) }
        }
        Text("Customize native Vesper components. Extensions are off until you enable them.",color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassActionButton({picker.launch(arrayOf("*/*"))},Modifier.weight(1f),enabled=!busy && pending==null){Text("Import file")}
            GlassActionButton({run{pending=ExtensionStore.previewExample(context)}},Modifier.weight(1f),enabled=!busy && pending==null){Text("Try example")}
        }
        pending?.let{item->
            Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Review extension",color=Ink,fontWeight=FontWeight.Medium)
                Text(item.spec.name+" · "+item.spec.version,color=Ink,fontSize=18.sp)
                Text(item.spec.id,color=Muted,fontSize=12.sp)
                for(card in item.spec.cards) {
                    Text(card.slot.name.lowercase().replaceFirstChar{it.uppercase()}+" · "+card.title,color=Ink,fontSize=13.sp)
                    for(component in card.components)when(component) {
                        is ExtensionComponent.Text->Text(component.text,color=Muted,fontSize=12.sp)
                        is ExtensionComponent.Button->Text("Button: "+component.label+" → "+component.action.name.lowercase(),color=Muted,fontSize=12.sp)
                        ExtensionComponent.Divider->HorizontalDivider(color=Ink.copy(alpha=.12f))
                    }
                }
                fun labels(keys:Collection<String>)=keys.joinToString(", "){key->extensionShelfKeys.entries.firstOrNull{it.value==key}?.key ?: key}
                if(item.spec.home.moveToTop.isNotEmpty())Text("Move Home shelves to top: "+labels(item.spec.home.moveToTop),color=Muted,fontSize=12.sp)
                if(item.spec.home.hide.isNotEmpty())Text("Hide Home shelves: "+labels(item.spec.home.hide),color=Muted,fontSize=12.sp)
                Text("UI and on-tap navigation only. No access to accounts, files, playback data or network.",color=Muted,fontSize=12.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    GlassActionButton({pending=null},Modifier.weight(1f),enabled=!busy){Text("Cancel")}
                    GlassActionButton({run{ExtensionStore.install(context,item);pending=null}},Modifier.weight(1f),enabled=!busy){Text("Install")}
                }
            }
        }
        error?.let{Text(it,color=Accent,fontSize=13.sp)}
        if(items.isEmpty())Text("No extensions installed",color=Muted,fontSize=14.sp)
        for((index,item) in items.withIndex())key(item.spec.id){
            Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Column(Modifier.weight(1f)){
                        Text(item.spec.name,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                        Text(item.spec.version+" · "+if(item.enabled)"Enabled" else "Disabled",color=Muted,fontSize=12.sp)
                    }
                    LiquidGlassSwitch(checked=item.enabled,onCheckedChange={value->run{ExtensionStore.setEnabled(context,item.spec.id,value)}},
                        modifier=Modifier.semantics{contentDescription="Enable "+item.spec.name})
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    GlassActionButton({run{ExtensionStore.move(context,item.spec.id,-1)}},Modifier.weight(1f),enabled=!busy && index>0){Text("Move up")}
                    GlassActionButton({run{ExtensionStore.move(context,item.spec.id,1)}},Modifier.weight(1f),enabled=!busy && index<items.lastIndex){Text("Move down")}
                    GlassActionButton({run{ExtensionStore.remove(context,item.spec.id)}},enabled=!busy){Text("Remove")}
                }
            }
        }
        if(items.any{it.enabled})GlassActionButton({run{ExtensionStore.disableAll(context)}},Modifier.fillMaxWidth(),enabled=!busy){Text("Disable all")}
    }
}
