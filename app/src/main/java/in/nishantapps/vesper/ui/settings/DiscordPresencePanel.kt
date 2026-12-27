package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.model.queueOrigin
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.integration.discord.*
import `in`.nishantapps.vesper.ui.components.*
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DiscordRichPresenceSection(m:RoomModel) {
    // Defense in depth for stale navigation state; never render the preview or controls before auth.
    if(observeDiscordIntegrationStatus()!=DiscordAccountStatus.CONNECTED)return
    val context=LocalContext.current.applicationContext
    val online=rememberValidatedInternet()
    val available=BuildConfig.DISCORD_PRESENCE_AVAILABLE
    if(!available) {
        DiscordAccountLinkPanel(m,online)
        if(online)DiscordActivityPreview(m,true,true,false)
        Text(stringResource(R.string.ui_discord_oauth_not_rpc),Modifier.padding(horizontal=10.dp),color=Muted,fontSize=12.sp)
        return
    }
    val prefs=remember(context){DiscordPresencePreferences.get(context)}
    val discord=DiscordNative
    val status by discord.status.collectAsState()
    val delivery by discord.delivery.collectAsState()
    val username by discord.username.collectAsState()
    val avatarUrl by discord.avatar.collectAsState()
    val saved by discord.saved.collectAsState()
    val avatar by produceState<ImageBitmap?>(null,avatarUrl,online,status) {
        value=null
        if(online && status==3 && avatarUrl!=null) value=withContext(Dispatchers.IO){loadDiscordAvatar(avatarUrl)?.asImageBitmap()}
    }
    val key=DiscordPresencePreferences.KEY
    var enabled by remember(prefs){mutableStateOf(prefs.getBoolean(key,false))}
    var showArtist by remember(prefs){mutableStateOf(prefs.getBoolean(DiscordPresencePreferences.ARTIST,true))}
    var showProgress by remember(prefs){mutableStateOf(prefs.getBoolean(DiscordPresencePreferences.PROGRESS,true))}
    var showArtwork by remember(prefs){mutableStateOf(prefs.getBoolean(DiscordPresencePreferences.ARTWORK,false))}
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,name ->
            if(name==key || name==null)enabled=prefs.getBoolean(key,false)
            if(name==DiscordPresencePreferences.ARTIST || name==null)showArtist=prefs.getBoolean(DiscordPresencePreferences.ARTIST,true)
            if(name==DiscordPresencePreferences.PROGRESS || name==null)showProgress=prefs.getBoolean(DiscordPresencePreferences.PROGRESS,true)
            if(name==DiscordPresencePreferences.ARTWORK || name==null)showArtwork=prefs.getBoolean(DiscordPresencePreferences.ARTWORK,false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose{prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val connection=when {
        !available -> R.string.ui_discord_sdk_unavailable
        !online -> R.string.ui_discord_offline
        status==1 -> R.string.ui_discord_authorizing
        status==2 -> R.string.ui_discord_connecting
        status==3 -> R.string.ui_discord_connected
        status==4 -> R.string.ui_discord_connection_failed
        else -> R.string.ui_discord_disconnected
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            DiscordServiceLogo()
            Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.ui_integration_discord),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
                Text(if(online && status==3 && username.isNotBlank()) "@$username" else stringResource(connection),
                    color=if(online && status==3)Accent else Muted,fontSize=12.sp)
            }
            if(online && status==3 && avatar!=null)Image(avatar!!,null,
                Modifier.size(40.dp).clip(CircleShape),contentScale=ContentScale.Crop)
        }
        if(online)DiscordActivityPreview(m,showArtist,showProgress,showArtwork)
        else Text(stringResource(R.string.ui_discord_offline_description),Modifier.padding(horizontal=10.dp),
            color=Muted,fontSize=13.sp)
        if(!available) {
            Text(stringResource(R.string.ui_discord_sdk_unavailable_description),Modifier.padding(horizontal=10.dp),
                color=Muted,fontSize=13.sp)
        } else {
            if(online || status in 1..3 || enabled || saved) {
                Text(stringResource(R.string.ui_connected_services),Modifier.padding(horizontal=10.dp),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                if(online && status in listOf(0,4)) {
                    GlassActionButton(onClick={
                        prefs.edit().putBoolean(key,false).apply()
                        discord.connect()
                    },modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_discord_connect)) }
                    Text(stringResource(R.string.ui_discord_presence_requirement),Modifier.padding(horizontal=10.dp),color=Muted,fontSize=12.sp)
                }
                if(status in 1..3 || enabled || saved) {
                    TextButton(onClick={discord.disconnect()},modifier=Modifier.align(Alignment.Start)) {
                        Text(stringResource(R.string.ui_discord_disconnect),color=Accent)
                    }
                }
                if((status==3 && online) || enabled) {
                    DiscordToggle(stringResource(R.string.ui_discord_presence_enable),stringResource(R.string.ui_discord_presence_privacy),enabled) {
                        // Turning sharing ON is separate from signing in, and only allowed when connected.
                        if(!it || online && status==3)prefs.edit().putBoolean(key,it).apply()
                    }
                    if(online && enabled && delivery!=0)Text(stringResource(if(delivery>0)R.string.ui_discord_presence_sent else R.string.ui_discord_presence_failed),
                        Modifier.padding(horizontal=10.dp),color=Muted,fontSize=12.sp)
                }
            }
        }
        if(online && available) {
            HorizontalDivider(color=Ink.copy(alpha=.08f))
            Text(stringResource(R.string.ui_discord_customize),Modifier.padding(horizontal=10.dp),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
            DiscordToggle(stringResource(R.string.ui_discord_show_artist),stringResource(R.string.ui_discord_show_artist_description),showArtist) {
                prefs.edit().putBoolean(DiscordPresencePreferences.ARTIST,it).apply()
            }
            DiscordToggle(stringResource(R.string.ui_discord_show_progress),stringResource(R.string.ui_discord_show_progress_description),showProgress) {
                prefs.edit().putBoolean(DiscordPresencePreferences.PROGRESS,it).apply()
            }
            DiscordToggle(stringResource(R.string.ui_discord_show_artwork),stringResource(R.string.ui_discord_show_artwork_description),showArtwork) {
                prefs.edit().putBoolean(DiscordPresencePreferences.ARTWORK,it).apply()
            }
        }
    }
}

@Composable
private fun DiscordToggle(title:String,description:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title,color=Ink,fontSize=15.sp)
            Text(description,color=Muted,fontSize=12.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange,modifier=Modifier.semantics{contentDescription=title})
    }
}

/** The preview is local UI, and is not shown when Internet access is unavailable. */
@Composable
internal fun rememberValidatedInternet():Boolean {
    val context=LocalContext.current.applicationContext
    val online by produceState(initialValue=false,key1=context) {
        val manager=context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@produceState
        fun refresh() {
            value=runCatching {
                manager.getNetworkCapabilities(manager.activeNetwork)
                    ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
            }.getOrDefault(false)
        }
        val callback=object:ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network:Network)=refresh()
            override fun onCapabilitiesChanged(network:Network,capabilities:NetworkCapabilities)=refresh()
            override fun onLost(network:Network)=refresh()
        }
        val registered=runCatching{manager.registerDefaultNetworkCallback(callback)}.isSuccess
        refresh()
        awaitDispose { if(registered)runCatching{manager.unregisterNetworkCallback(callback)} }
    }
    return online
}

@Composable
private fun DiscordActivityPreview(m:RoomModel,showArtist:Boolean,showProgress:Boolean,showArtwork:Boolean) {
    val record=m.currentRecord
    val track=if(m.playing)record?.tracks?.getOrNull(m.trackIndex) else null
    val example=track==null
    val title=track?.title ?: stringResource(R.string.ui_discord_example_track)
    val artist=if(showArtist)
        track?.artist ?: record?.artist ?: stringResource(R.string.ui_discord_example_artist)
        else null
    val artwork=if(showArtwork && track!=null && record!=null) publicDiscordArtwork(track.id,track.artUri ?: track.queueOrigin(record).artUri) else null
    val duration=if(example)183000L else m.duration.takeIf{it>0} ?: ((track?.seconds ?: 0)*1000L)
    val elapsed=if(example)47000L else m.position.coerceIn(0L,duration.coerceAtLeast(0L))
    fun time(ms:Long):String {
        val seconds=ms.coerceAtLeast(0)/1000L
        return "%d:%02d".format(seconds/60,seconds%60)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.ui_discord_presence_preview),color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.copy(alpha=.055f))
            .padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_discord_listening_to_vesper),Modifier.weight(1f),color=Ink,fontSize=12.sp)
                Icon(RecordIcons.Discord,null,tint=Color(0xff5865f2),modifier=Modifier.size(18.dp))
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                val cover=Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
                if(record!=null && artwork!=null)Cover(record.copy(art=0,artUri=artwork),cover,decodeSize=52.dp)
                else Box(cover.background(Color(0xff5865f2).copy(alpha=.15f)),contentAlignment=Alignment.Center) {
                    Image(painterResource(R.drawable.ic_vesper),null,Modifier.size(44.dp))
                }
                Column(Modifier.weight(1f).padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(title,color=Ink,fontSize=14.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(artist!=null)Text(artist,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(showProgress && duration>0) {
                        LinearProgressIndicator(progress={(elapsed.toFloat()/duration.toFloat()).coerceIn(0f,1f)},
                            modifier=Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                            color=Accent,trackColor=Ink.copy(alpha=.12f))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(time(elapsed),color=Muted,fontSize=10.sp)
                            Text(time(duration),color=Muted,fontSize=10.sp)
                        }
                    }
                }
            }
        }
        Text(stringResource(if(example)R.string.ui_discord_example_preview else R.string.ui_discord_local_preview),
            color=Muted,fontSize=11.sp)
    }
}
