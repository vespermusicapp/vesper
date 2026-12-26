package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.integration.discord.DiscordNative
import `in`.nishantapps.vesper.integration.discord.DiscordAccountOAuth
import `in`.nishantapps.vesper.integration.discord.DiscordAccountStatus
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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

@Composable
internal fun IntegrationsDirectory(onOpenDiscord:()->Unit) {
    val online=rememberValidatedInternet()
    val status by DiscordNative.status.collectAsState()
    val account by DiscordAccountOAuth.state.collectAsState()
    val context=LocalContext.current.applicationContext
    LaunchedEffect(online){if(online && !BuildConfig.DISCORD_PRESENCE_AVAILABLE)DiscordAccountOAuth.restore(context)}
    val discordStatus=when {
        !online -> R.string.ui_discord_offline
        !BuildConfig.DISCORD_PRESENCE_AVAILABLE -> when(account.status) {
            DiscordAccountStatus.CONNECTED -> R.string.ui_connected
            DiscordAccountStatus.AUTHORIZING -> R.string.ui_discord_authorizing
            DiscordAccountStatus.CONNECTING -> R.string.ui_discord_connecting
            DiscordAccountStatus.ERROR -> R.string.ui_discord_status_error
            else -> R.string.ui_not_connected
        }
        status==3 -> R.string.ui_connected
        status==1 -> R.string.ui_discord_authorizing
        status==2 -> R.string.ui_discord_connecting
        status==4 -> R.string.ui_discord_status_error
        else -> R.string.ui_not_connected
    }
    Column(Modifier.fillMaxWidth()) {
        IntegrationRow(
            title=stringResource(R.string.ui_integration_discord),
            subtitle=stringResource(R.string.ui_integration_discord_subtitle),
            status=stringResource(discordStatus),
            active=online && (if(BuildConfig.DISCORD_PRESENCE_AVAILABLE)status==3 else account.status==DiscordAccountStatus.CONNECTED),
            onClick=onOpenDiscord,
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
    logo:@Composable ()->Unit) {
    Row(Modifier.fillMaxWidth().then(if(onClick!=null) Modifier.semantics { testTagsAsResourceId=true; testTag="vesper_settings_discord" } else Modifier).adaptiveFocusOutline(14).clip(RoundedCornerShape(14.dp))
        .then(if(onClick!=null)Modifier.clickable(role=Role.Button,onClick=onClick) else Modifier)
        .padding(horizontal=10.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
        logo()
        Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
            Text(subtitle,color=Muted,fontSize=12.sp)
            Text(status,color=if(active)Accent else Muted,fontSize=11.sp)
        }
        if(onClick!=null)Icon(RecordIcons.Chevron,null,tint=Muted,modifier=Modifier.size(20.dp))
    }
}
