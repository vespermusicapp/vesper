package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun YoutubeAccountSettingsPage(m:RoomModel,onLogin:()->Unit) {
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text(if(m.youtubeAccountBusy)stringResource(R.string.ui_checking_account) else if(m.youtubeAccountConnected)
            m.youtubeAccountName ?: stringResource(R.string.ui_connected) else stringResource(R.string.ui_not_connected),
            color=Ink,fontSize=18.sp)
        m.youtubeAccountInfo?.let { info ->
            listOfNotNull(info.email,info.channelHandle).takeIf{it.isNotEmpty()}?.let {
                Text(it.joinToString(" · "),color=Muted,fontSize=13.sp)
            }
        }
        Text(stringResource(R.string.ui_connect_your_account_to_personalize_browsing_and_authenticate),color=Muted,fontSize=13.sp)
        m.youtubeAccountError?.let{Text(it,color=Accent,fontSize=13.sp)}
        if(m.youtubeAccountSaved)GlassActionButton(onClick=m::disconnectYoutubeAccount,enabled=!m.youtubeAccountBusy,modifier=Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.ui_disconnect_account))
        }
        if(!m.youtubeAccountConnected)GlassActionButton(onClick=onLogin,enabled=!m.youtubeAccountBusy,modifier=Modifier.fillMaxWidth()) {
            Text(stringResource(if(m.youtubeAccountSaved) R.string.ui_reconnect_account else R.string.ui_sign_in_with_google))
        }
    }
}
