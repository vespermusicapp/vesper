package `in`.nishantapps.vesper.ui.settings

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.data.downloads.formatBytes
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.localization.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Platform and playback settings stay host-owned; a pack can request this page, never edit its storage. */
@Composable
internal fun CorePreferencesPanel() {
    AudioCacheSettings()
    SettingsGroup(stringResource(R.string.ui_slider_haptics)) {
        SliderHapticSettings()
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun AudioCacheSettings() {
    val context=LocalContext.current.applicationContext
    val cache=remember(context){SharedAudioCache.of(context)}
    var stats by remember{mutableStateOf<AudioCacheStats?>(null)}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    LaunchedEffect(cache) {
        while(true){stats=withContext(Dispatchers.IO){cache.stats()};delay(1500)}
    }
    SettingsGroup(stringResource(R.string.ui_streaming_cache)) {
        val current=stats
        Text(stringResource(R.string.ui_experimental_cache_for_eligible_streams_off_by_default_downloa),
            Modifier.padding(horizontal=12.dp),color=Muted,fontSize=13.sp,lineHeight=18.sp)
        if(current==null)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
        else {
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text(formatBytes(current.bytes)+stringResource(R.string.ui_cached),color=Ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                Text(if(current.limitMb==0)stringResource(R.string.ui_off) else stringResource(R.string.ui_value_mb , (current.limitMb).toString()),color=Muted,fontSize=12.sp)
            }
            if(current.limitMb>0) {
                Text(formatBytes(current.hitBytes)+stringResource(R.string.ui_read_from_cache)+formatBytes(current.upstreamBytes)+stringResource(R.string.ui_from_source),
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
                if(current.fallbackCount>0)Text(stringResource(R.string.ui_cache_fallback)+current.fallbackCount,
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
                if(!current.available)Text(stringResource(R.string.ui_cache_storage_unavailable_playback_uses_the_source),
                    Modifier.padding(horizontal=12.dp),color=Muted,fontSize=12.sp)
            }
            if(current.limitMb>0)LinearProgressIndicator(progress={(current.bytes/(current.limitMb*1048576f)).coerceIn(0f,1f)},
                modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp),color=Accent)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                AUDIO_CACHE_LIMITS.forEach{limit->
                    GlassChoiceChip(selected=current.limitMb==limit,
                        onClick={if(!busy){busy=true;scope.launch{try{stats=withContext(Dispatchers.IO){cache.setLimit(limit);cache.stats()}}finally{busy=false}}}},
                        label={Text(if(limit==0)stringResource(R.string.ui_off) else if(limit==1024)stringResource(R.string.ui_1_gb) else stringResource(R.string.ui_value_mb , (limit).toString()),fontSize=11.sp)})
                }
            }
            SettingsLink(stringResource(R.string.ui_clear_streaming_cache),if(current.clearing)stringResource(R.string.ui_finishes_when_active_readers_close) else stringResource(R.string.ui_remove_temporary_audio_keep_downloads)) {
                if(!busy){busy=true;scope.launch{try{stats=withContext(Dispatchers.IO){cache.clear();cache.stats()}}finally{busy=false}}}
            }
        }
    }
}

@Composable
private fun SliderHapticSettings() {
    val context=LocalContext.current
    val view=androidx.compose.ui.platform.LocalView.current
    val preferences=remember(context){SliderHapticPreferences(context)}
    val output=remember(view){SliderHapticOutput(view)}
    var mode by remember(preferences){mutableStateOf(preferences.mode)}
    var expanded by remember{mutableStateOf(false)}
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().adaptiveFocusOutline(16).clip(RoundedCornerShape(16.dp))
            .clickable(role=Role.Button,onClick={expanded=true}).padding(horizontal=15.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_slider_haptics_scope),Modifier.weight(1f),color=Ink,fontSize=15.sp)
            Text(stringResource(mode.labelRes),color=Accent,fontSize=13.sp)
            Spacer(Modifier.width(6.dp))
            Icon(RecordIcons.Down,null,tint=Muted,modifier=Modifier.size(18.dp))
        }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
            SliderHapticMode.entries.forEach { choice ->
                DropdownMenuItem(text={Text(stringResource(choice.labelRes))},
                    trailingIcon={if(mode==choice)Icon(RecordIcons.Done,null,tint=Accent)},
                    onClick={
                        mode=choice
                        preferences.mode=choice
                        expanded=false
                        output.tick(discrete=true,mode=choice)
                    })
            }
        }
    }
}

@Composable
private fun SettingsGroup(title:String,content:@Composable ColumnScope.()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Text(uiText(title),Modifier.padding(start=4.dp),color=Ink,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
        Column(Modifier.fillMaxWidth(),content=content)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(horizontal=14.dp),color=Ink.copy(alpha=.08f))
}

@Composable
private fun SettingsLink(title:String,subtitle:String,onClick:()->Unit) {
    Column(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).padding(12.dp)) {
        Text(title,color=Ink,fontWeight=FontWeight.SemiBold)
        Text(subtitle,color=Muted,fontSize=12.sp)
    }
}

@Composable
private fun SettingsToggle(title:String,subtitle:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(uiText(title),color=Ink,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
            Text(uiText(subtitle),color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange,modifier=Modifier.semantics { contentDescription=title })
    }
}
