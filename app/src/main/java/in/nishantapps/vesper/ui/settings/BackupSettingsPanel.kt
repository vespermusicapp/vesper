package `in`.nishantapps.vesper.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.backup.*
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BackupSettingsPanel(m:RoomModel) {
    val context=LocalContext.current.applicationContext
    val jobs=rememberCoroutineScope()
    var exportSelection by remember{mutableStateOf(BackupSelection(history=false))}
    var selection by remember{mutableStateOf(BackupSelection())}
    var preview by remember{mutableStateOf<VesperBackup?>(null)}
    var previewScope by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf<String?>(null)}
    var exporting by remember{mutableStateOf<Pair<VesperBackup,BackupSelection>?>(null)}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        val snapshot=exporting
        exporting=null
        if(uri!=null && snapshot!=null){
            busy=true;status=null
            jobs.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val json=VesperBackupCodec.encode(snapshot.first,snapshot.second)
                        context.contentResolver.openOutputStream(uri,"wt")?.bufferedWriter(Charsets.UTF_8)?.use{it.write(json)}
                            ?: error("Destination unavailable")
                    }
                    status="Backup saved."
                }catch(e:CancellationException){throw e}
                catch(_:Exception){status="Could not save backup."}
                finally{busy=false}
            }
        }
    }
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){
            busy=true;preview=null;status=null
            val scope=playbackScope(context)
            jobs.launch {
                try {
                    val backup=withContext(Dispatchers.IO){
                        val raw=context.contentResolver.openInputStream(uri)?.use(VesperBackupCodec::readBounded)
                            ?: error("Unreadable backup")
                        VesperBackupCodec.decode(raw)
                    }
                    check(scope==playbackScope(context))
                    previewScope=scope
                    selection=BackupSelection(settings=backup.settings!=null,playlists=backup.playlists.isNotEmpty(),
                        likes=backup.likes.isNotEmpty(),history=false)
                    preview=backup
                }catch(e:CancellationException){throw e}
                catch(_:Exception){status="Invalid, unsupported or unreadable backup. Nothing restored."}
                finally{busy=false}
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        if(preview==null) {
            Text("Export a portable backup",color=Ink,fontSize=15.sp)
            BackupChoices(exportSelection,{exportSelection=it},!busy)
            Text("Backups are readable JSON files. Song names and listening history are private; store them somewhere you trust.",
                color=Muted,fontSize=12.sp)
            GlassActionButton(onClick={
                exporting=m.backupSnapshot() to exportSelection
                save.launch("vesper-backup-"+java.time.LocalDate.now()+".json")
            },modifier=Modifier.fillMaxWidth(),enabled=!busy && exporting==null && exportSelection.any()){Text("Export backup")}
            GlassActionButton(onClick={open.launch(arrayOf("application/json","text/plain","application/octet-stream"))},
                modifier=Modifier.fillMaxWidth(),enabled=!busy && exporting==null){Text("Choose backup to restore")}
        } else preview?.let{backup->
            Text("Restore preview",color=Ink,fontSize=17.sp)
            Text("Choose what to import. Existing playlists and likes are kept. Selected settings replace their current values.",
                color=Muted,fontSize=12.sp)
            val merge=remember(backup,selection,m.nativePlaylists,m.liked,m.localRecords,m.listeningHistory){
                m.backupPreview(backup,selection)
            }
            BackupChoices(selection,{selection=it},!busy,backup)
            Text("${merge.addedPlaylists} new playlists · ${merge.addedLikes} new likes · ${merge.addedHistory} new history entries",
                color=Ink,fontSize=13.sp)
            if(merge.skippedLocal>0 || merge.skippedPlaylists>0)
                Text("${merge.skippedLocal} unmatched local references · ${merge.skippedPlaylists} existing or over-limit playlists skipped",
                    color=Muted,fontSize=12.sp)
            if(selection.history)Text("History will be merged into the currently selected Vesper account scope, subject to its storage limit.",
                color=Muted,fontSize=12.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                GlassActionButton(onClick={preview=null;status=null},modifier=Modifier.weight(1f),enabled=!busy){Text("Cancel")}
                GlassActionButton(onClick={
                    try{
                        val result=m.restoreBackup(backup,selection,previewScope)
                        preview=null
                        status="Restored ${result.addedPlaylists} playlists, ${result.addedLikes} likes and ${result.addedHistory} history entries."
                    }catch(_:Exception){status="Restore could not finish. Check your library and try again."}
                },modifier=Modifier.weight(1f),enabled=!busy && selection.any() && !m.playlistSyncBusy && !m.playlistTransferBusy){Text("Restore selected")}
            }
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
        status?.let{Text(it,color=Muted,fontSize=13.sp)}
    }
}
private fun BackupSelection.any()=settings||playlists||likes||history

@Composable
private fun BackupChoices(value:BackupSelection,change:(BackupSelection)->Unit,enabled:Boolean,backup:VesperBackup?=null) {
    @Composable fun option(label:String,checked:Boolean,available:Boolean,onChange:(Boolean)->Unit){
        Row(Modifier.fillMaxWidth().toggleable(checked,enabled=enabled&&available,role=Role.Checkbox,onValueChange=onChange)
            .padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
            Checkbox(checked=checked,onCheckedChange=null,enabled=enabled&&available)
            Text(label,Modifier.padding(start=10.dp),color=if(available)Ink else Muted,fontSize=14.sp)
        }
    }
    option("Playback and appearance settings",value.settings,backup==null||backup.settings!=null){change(value.copy(settings=it))}
    option("Playlists"+(backup?.let{" (${it.playlists.size})"}?:""),value.playlists,backup==null||backup.playlists.isNotEmpty()){change(value.copy(playlists=it))}
    option("Liked songs"+(backup?.let{" (${it.likes.size})"}?:""),value.likes,backup==null||backup.likes.isNotEmpty()){change(value.copy(likes=it))}
    option("Listening history"+(backup?.let{" (${it.history.size})"}?:""),value.history,backup==null||backup.history.isNotEmpty()){change(value.copy(history=it))}
}
