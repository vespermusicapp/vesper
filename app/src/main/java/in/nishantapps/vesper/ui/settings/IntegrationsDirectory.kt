package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.integration.discord.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun currentDiscordIntegrationStatus(): DiscordAccountStatus =
    if(BuildConfig.DISCORD_PRESENCE_AVAILABLE)discordNativeAccountStatus(DiscordNative.status.value)
    else DiscordAccountOAuth.state.value.status

@Composable
internal fun observeDiscordIntegrationStatus(): DiscordAccountStatus {
    return if (BuildConfig.DISCORD_PRESENCE_AVAILABLE) {
        val status by DiscordNative.status.collectAsState()
        discordNativeAccountStatus(status)
    } else {
        val account by DiscordAccountOAuth.state.collectAsState()
        account.status
    }
}

internal fun currentDiscordDetailsAccess():Boolean =
    if(BuildConfig.DISCORD_PRESENCE_AVAILABLE)currentDiscordIntegrationStatus()==DiscordAccountStatus.CONNECTED
    else discordAccountAllowsDetails(DiscordAccountOAuth.state.value)

@Composable
internal fun observeDiscordDetailsAccess():Boolean {
    return if(BuildConfig.DISCORD_PRESENCE_AVAILABLE) {
        observeDiscordIntegrationStatus()==DiscordAccountStatus.CONNECTED
    } else {
        val account by DiscordAccountOAuth.state.collectAsState()
        discordAccountAllowsDetails(account)
    }
}

@Composable
internal fun IntegrationsDirectory(onOpenDiscord:()->Unit) {
    val online=rememberValidatedInternet()
    val status=observeDiscordIntegrationStatus()
    val context=LocalContext.current
    val action=discordEntryAction(online,status)
    var openAfterAuth by rememberSaveable { mutableStateOf(false) }
    var startedHere by rememberSaveable { mutableStateOf(false) }
    val openDetails by rememberUpdatedState(onOpenDiscord)
    LaunchedEffect(online){if(online && !BuildConfig.DISCORD_PRESENCE_AVAILABLE)DiscordAccountOAuth.restore(context.applicationContext)}
    LaunchedEffect(status,openAfterAuth) {
        if(openAfterAuth) {
            when(currentDiscordIntegrationStatus()) {
                DiscordAccountStatus.CONNECTED -> {
                    openAfterAuth=false
                    startedHere=false
                    openDetails()
                }
                DiscordAccountStatus.ERROR,DiscordAccountStatus.DISCONNECTED -> {
                    openAfterAuth=false
                    startedHere=false
                }
                else -> Unit
            }
        }
    }
    val busy=status==DiscordAccountStatus.AUTHORIZING || status==DiscordAccountStatus.CONNECTING
    val discordStatus=when {
        !online -> R.string.ui_discord_offline
        status==DiscordAccountStatus.CONNECTED -> R.string.ui_connected
        status==DiscordAccountStatus.AUTHORIZING -> R.string.ui_discord_authorizing
        status==DiscordAccountStatus.CONNECTING -> R.string.ui_discord_connecting
        status==DiscordAccountStatus.ERROR -> R.string.ui_discord_status_error
        else -> R.string.ui_not_connected
    }
    Column(Modifier.fillMaxWidth()) {
        IntegrationRow(
            title=stringResource(R.string.ui_integration_discord),
            subtitle=stringResource(R.string.ui_integration_discord_subtitle),
            status=stringResource(discordStatus),
            active=online && status==DiscordAccountStatus.CONNECTED,
            enabled=action!=DiscordEntryAction.OFFLINE && !(busy && openAfterAuth),
            busy=busy,
            onClick={
                when(discordEntryAction(online,currentDiscordIntegrationStatus())) {
                    DiscordEntryAction.OPEN_DETAILS -> openDetails()
                    DiscordEntryAction.WAIT -> openAfterAuth=true
                    DiscordEntryAction.AUTHORIZE -> {
                        openAfterAuth=true
                        startedHere=true
                        if(BuildConfig.DISCORD_PRESENCE_AVAILABLE) {
                            DiscordPresencePreferences.get(context.applicationContext).edit()
                                .putBoolean(DiscordPresencePreferences.KEY,false).apply()
                            DiscordNative.connect()
                        } else DiscordAccountOAuth.connect(context)
                    }
                    DiscordEntryAction.OFFLINE -> Unit
                }
            },
            onCancel=if(busy && openAfterAuth) ({
                openAfterAuth=false
                val current=currentDiscordIntegrationStatus()
                if(startedHere && current in setOf(DiscordAccountStatus.AUTHORIZING,DiscordAccountStatus.CONNECTING)) {
                    if(BuildConfig.DISCORD_PRESENCE_AVAILABLE) DiscordNative.disconnect()
                    else DiscordAccountOAuth.cancelAuthorization(context.applicationContext)
                }
                startedHere=false
            }) else null,
            logo={DiscordServiceLogo()}
        )
        HorizontalDivider(Modifier.padding(start=66.dp),color=Ink.copy(alpha=.08f))
        IntegrationRow(
            title=stringResource(R.string.ui_integration_lastfm),
            subtitle=stringResource(R.string.ui_integration_lastfm_subtitle),
            status=stringResource(R.string.ui_integration_not_configured),
            active=false,
            onClick=null,
            logo={
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xffb90000)),
                    contentAlignment=Alignment.Center) {
                    Image(painterResource(R.drawable.ic_integration_lastdotfm),null,Modifier.size(25.dp))
                }
            }
        )
    }
}

@Composable
internal fun DiscordServiceLogo() {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xff5865f2)),
        contentAlignment=Alignment.Center) {
        Image(painterResource(R.drawable.ic_integration_discord),null,Modifier.size(25.dp))
    }
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun IntegrationRow(title:String,subtitle:String,status:String,active:Boolean,onClick:(()->Unit)?,
    enabled:Boolean=true,busy:Boolean=false,onCancel:(()->Unit)?=null,
    logo:@Composable ()->Unit) {
    Row(Modifier.fillMaxWidth().then(if(onClick!=null) Modifier.semantics { testTagsAsResourceId=true; testTag="vesper_settings_discord" } else Modifier).adaptiveFocusOutline(14).clip(RoundedCornerShape(14.dp))
        .then(if(onClick!=null)Modifier.clickable(enabled=enabled,role=Role.Button,onClick=onClick) else Modifier)
        .padding(horizontal=10.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
        logo()
        Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
            Text(subtitle,color=Muted,fontSize=12.sp)
            Text(status,color=if(active)Accent else Muted,fontSize=11.sp)
        }
        when {
            onCancel!=null -> IconButton(onClick=onCancel,modifier=Modifier.size(48.dp)) {
                Icon(RecordIcons.Close,stringResource(R.string.ui_cancel),tint=Muted,modifier=Modifier.size(20.dp))
            }
            busy -> CircularProgressIndicator(Modifier.size(18.dp),color=Accent,strokeWidth=2.dp)
            onClick!=null -> Icon(RecordIcons.Chevron,null,tint=if(enabled)Muted else Muted.copy(alpha=.45f),modifier=Modifier.size(20.dp))
        }
    }
}
