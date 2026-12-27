package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.content.Intent
import android.net.Uri
import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.data.updates.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
internal fun UpdateOptions(controller:UpdateController,onChangelog:()->Unit,asPage:Boolean=false,onDone:()->Unit) {
    val context=LocalContext.current
    val result by controller.state.collectAsState()
    var message by remember{mutableStateOf<String?>(null)}
    fun open(url:String) {
        if(runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.isFailure)
            message=appText(R.string.ui_couldn_t_open_the_link_on_this_device)
    }
    val ready=result as? AppUpdateState.Ready
    val download=result as? AppUpdateState.Downloading
    val release=ready?.update?.release ?: download?.release
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().heightIn(max=maxHeight).padding(horizontal=if(asPage)0.dp else 16.dp).padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(!asPage)Headline(stringResource(R.string.ui_software_update),26)
                Text(stringResource(R.string.ui_installed_v)+BuildConfig.VERSION_NAME,color=Muted,fontSize=13.sp)
                when(val status=result) {
                    AppUpdateState.Checking->Row(Modifier.fillMaxWidth().glass(20).padding(16.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp),color=Accent,strokeWidth=2.dp)
                        Text(stringResource(R.string.ui_checking_for_updates),color=Ink,fontSize=15.sp)
                    }
                    AppUpdateState.Current->Text(stringResource(R.string.ui_you_re_up_to_date),color=Accent,fontSize=18.sp)
                    AppUpdateState.Unavailable->Text(stringResource(R.string.ui_no_public_stable_release_is_available_yet_or_the_repository_is),color=Muted,fontSize=14.sp,lineHeight=20.sp)
                    is AppUpdateState.Failed->Text(status.message,color=Muted,fontSize=14.sp,lineHeight=20.sp)
                    is AppUpdateState.Downloading->Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),
                        verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.ui_downloading_0989b19f0)+status.release.tag,color=Accent,fontSize=17.sp,fontWeight=FontWeight.Medium)
                        if(status.total>0)LinearProgressIndicator(progress={ (status.bytes.toFloat()/status.total).coerceIn(0f,1f) },
                            modifier=Modifier.fillMaxWidth(),color=Accent)
                        else LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
                        Text(String.format(Locale.ROOT,"%.1f MB",status.bytes/1048576.0)+
                            if(status.total>0)String.format(Locale.ROOT," / %.1f MB",status.total/1048576.0) else "",
                            color=Muted,fontSize=13.sp)
                        Text(stringResource(R.string.ui_saving_privately_inside_vesper_you_can_keep_listening_while_it),color=Muted,fontSize=12.sp)
                    }
                    is AppUpdateState.Ready->Column(Modifier.fillMaxWidth().glass(20,1.15f).padding(14.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.ui_update_ready),color=Accent,fontSize=17.sp,fontWeight=FontWeight.Medium)
                        Text(status.update.release.tag,color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold)
                        Text(stringResource(R.string.ui_downloaded_and_verified_android_will_ask_you_to_confirm_instal),color=Muted,fontSize=13.sp,lineHeight=19.sp)
                    }
                }
                release?.let {
                    if(it.notes.isNotBlank())ReleaseTimeline(listOf(ReleaseNotes(it.tag,null,noteSections(it.notes))))
                    GlassActionButton({open(it.releaseUrl)},Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_view_release_on_github))}
                }
                if(result !is AppUpdateState.Checking && result !is AppUpdateState.Downloading && ready==null)
                    GlassActionButton({message=null;controller.check()},Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_check_again))}
                GlassActionButton(onChangelog,Modifier.fillMaxWidth()){Text(if(BuildConfig.DEBUG)stringResource(R.string.ui_preview_previous_release_changelog) else stringResource(R.string.ui_changelog))}
                GlassActionButton({open(UPDATE_RELEASES)},Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_all_releases_on_github))}
            }
            message?.let { Text(it,color=Accent,fontSize=12.sp,lineHeight=16.sp) }
            if(ready!=null)GlassActionButton({controller.install(context){message=it}},Modifier.fillMaxWidth()) {
                androidx.compose.material3.Icon(RecordIcons.Download,null,Modifier.size(19.dp),tint=Accent)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_install_update),color=Accent)
            }
            GlassActionButton(onDone,Modifier.fillMaxWidth()){Text(if(ready!=null)stringResource(R.string.ui_later) else stringResource(R.string.ui_done))}
        }
    }
}
