package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.uiText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.playback.audio.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun PlaybackOptions(m: RoomModel,onOpenEqualizer:()->Unit) {
    val audio=m.soundSettings
    LaunchedEffect(Unit){while(true){m.refreshDeviceEq();delay(2000)}}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        PlaybackSection(AudioIcons.Streaming,stringResource(R.string.ui_streaming_quality))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            QualityPreference.entries.forEach { q ->
                AudioChoice(selected=audio.quality==q,onClick={m.updateSoundSettings(audio.copy(quality=q))},
                    label=uiText(q.label),modifier=Modifier.weight(1f))
            }
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Row(Modifier.fillMaxWidth().semantics { testTagsAsResourceId=true; testTag="vesper_settings_equalizer" }.clip(RoundedCornerShape(12.dp)).clickable(onClick=onOpenEqualizer).padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(AudioIcons.Equalizer,null,tint=Accent,modifier=Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text(stringResource(R.string.ui_eq_room),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                Text(if(!audio.equalizer)stringResource(R.string.ui_off) else if(audio.parametric.enabled)
                    stringResource(R.string.ui_parametric_eq) else uiText(audio.preset.label),color=Muted,fontSize=12.sp)
            }
            Icon(RecordIcons.Chevron,null,tint=Ink)
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        PlaybackSection(AudioIcons.Balance,stringResource(R.string.ui_stereo_balance))
        val (left,right)=stereoGains(audio.balance)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_l_value , ((left*100).roundToInt()).toString()),color=Ink,fontSize=13.sp)
            Text(if(audio.balance==0)stringResource(R.string.ui_centered) else if(audio.balance<0)stringResource(R.string.ui_left) else stringResource(R.string.ui_right),color=Muted,fontSize=12.sp)
            Text(stringResource(R.string.ui_r_value , ((right*100).roundToInt()).toString()),color=Ink,fontSize=13.sp)
        }
        GlassSlider(value=audio.balance.toFloat(),onValueChange={m.updateSoundSettings(audio.copy(balance=it.roundToInt()))},
            valueRange=-100f..100f,description=stringResource(R.string.ui_stereo_balance),fillOrigin=0f)
        if(audio.balance!=0) TextButton(onClick={m.updateSoundSettings(audio.copy(balance=0))},modifier=Modifier.align(Alignment.CenterHorizontally)) {
            Icon(RecordIcons.Sync,null,tint=Accent,modifier=Modifier.size(16.dp))
            Text(stringResource(R.string.ui_center_balance),color=Accent,modifier=Modifier.padding(start=6.dp))
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        PlaybackSwitch(AudioIcons.Leveling,stringResource(R.string.ui_volume_normalization),audio.normalization) {
            m.updateSoundSettings(audio.copy(normalization=it))
        }
        if(audio.normalization) {
            Text(stringResource(R.string.ui_normalization_strength),color=Ink,fontSize=14.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                LevelingTarget.entries.forEach { target ->
                    AudioChoice(selected=audio.levelingTarget==target,
                        onClick={m.updateSoundSettings(audio.copy(levelingTarget=target))},
                        label=uiText(target.label),modifier=Modifier.weight(1f))
                }
            }
        }
        PlaybackSwitch(AudioIcons.SkipSilence,stringResource(R.string.ui_skip_silence),audio.skipSilence) {
            m.updateSoundSettings(audio.copy(skipSilence=it))
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        PlaybackSection(AudioIcons.Crossfade,stringResource(R.string.ui_crossfade))
        Text(if(audio.crossfadeSeconds<=0)stringResource(R.string.ui_off_gapless_playlist_mode)
            else if(audio.adaptiveCrossfade)stringResource(R.string.ui_adaptive_up_to_values , (audio.crossfadeSeconds).toString())
            else stringResource(R.string.ui_fades_values_into_the_next_track , (audio.crossfadeSeconds).toString()),color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(0,3,6,9,12).forEach { seconds ->
                AudioChoice(selected=audio.crossfadeSeconds==seconds,onClick={m.updateSoundSettings(audio.copy(crossfadeSeconds=seconds))},
                    label=if(seconds==0)stringResource(R.string.ui_off) else stringResource(R.string.ui_values , (seconds).toString()),modifier=Modifier.weight(1f))
            }
        }
        if(audio.crossfadeSeconds>0)PlaybackSwitch(AudioIcons.AdaptiveCrossfade,stringResource(R.string.ui_adaptive_crossfade),audio.adaptiveCrossfade) {
            m.updateSoundSettings(audio.copy(adaptiveCrossfade=it))
        }
        if(audio.adaptiveCrossfade && audio.crossfadeSeconds>0)Text(stringResource(R.string.ui_local_and_downloaded_audio_can_be_analyzed_unavailable_analysi),color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        PlaybackSection(AudioIcons.Speed,stringResource(R.string.ui_playback_speed_value , ("%.2f".format(m.playbackSpeed)).toString()))
        GlassSlider(value=m.playbackSpeed,onValueChange={m.setAudioSettings(it,m.playbackPitch)},valueRange=.5f..2f,steps=5,description=stringResource(R.string.ui_playback_speed))
        PlaybackSection(AudioIcons.Pitch,stringResource(R.string.ui_pitch_value , ("%.2f".format(m.playbackPitch)).toString()))
        GlassSlider(value=m.playbackPitch,onValueChange={m.setAudioSettings(m.playbackSpeed,it)},valueRange=.75f..1.25f,steps=3,description=stringResource(R.string.ui_pitch),fillOrigin=1f)
        TextButton(onClick={m.setAudioSettings(1f,1f);m.updateSoundSettings(AudioPreferences())}) {
            Icon(RecordIcons.Sync,null,tint=Accent,modifier=Modifier.size(18.dp))
            Text(if(m.activeDeviceEq!=null)stringResource(R.string.ui_reset_audio_current_eq) else stringResource(R.string.ui_reset_audio_settings),
                color=Accent,modifier=Modifier.padding(start=8.dp))
        }
        if(FeatureFlags.SLEEP_TIMER) {
            HorizontalDivider(color=Ink.copy(alpha=.08f))
            SleepTimerControl(m)
        }
    }
}

@Composable
private fun PlaybackSection(icon:ImageVector,title:String) {
    Row(Modifier.fillMaxWidth().padding(top=4.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,tint=Accent,modifier=Modifier.size(22.dp))
        Text(title,Modifier.padding(start=10.dp),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
    }
}

@Composable
private fun PlaybackSwitch(icon:ImageVector,title:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,tint=if(checked)Accent else Muted,modifier=Modifier.size(22.dp))
        Text(title,Modifier.weight(1f).padding(horizontal=10.dp),color=Ink,fontSize=15.sp)
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange,modifier=Modifier.semantics { contentDescription=title })
    }
}

@Composable
internal fun DeviceEqualizerOptions(m:RoomModel,showToggle:Boolean=true) {
    if(showToggle)SoundSwitch(stringResource(R.string.ui_per_device_equalizer),stringResource(R.string.ui_remember_eq_separately_for_your_audio_outputs),m.deviceEqEnabled,m::enableDeviceEq)
    if(!m.deviceEqEnabled)return
    var menu by remember{mutableStateOf(false)}
    val active=m.activeDeviceEq
    val selection=m.deviceEqSelection
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(active?.label ?: stringResource(R.string.ui_default_eq),color=Ink,fontSize=15.sp)
            Text(if(active==null)stringResource(R.string.ui_using_default_settings) else if(active.key in m.deviceEqProfiles)stringResource(R.string.ui_saved_device_profile) else stringResource(R.string.ui_inherits_default_until_edited),
                color=Muted,fontSize=12.sp)
        }
        Box {
            GlassActionButton(onClick={menu=true}){Text(if(selection==AUTO_EQ_ROUTE)stringResource(R.string.ui_automatic) else if(selection==DEFAULT_EQ_ROUTE)stringResource(R.string.ui_default) else stringResource(R.string.ui_manual))}
            DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                DropdownMenuItem(text={Text(stringResource(R.string.ui_automatic_routing))},onClick={m.selectDeviceEq(AUTO_EQ_ROUTE);menu=false})
                DropdownMenuItem(text={Text(stringResource(R.string.ui_default_eq))},onClick={m.selectDeviceEq(DEFAULT_EQ_ROUTE);menu=false})
                m.deviceEqSnapshot.connected.forEach{route->
                    DropdownMenuItem(text={Text(route.label+(if(route.shared)stringResource(R.string.ui_shared) else ""))},
                        onClick={m.selectDeviceEq(route.key);menu=false})
                }
            }
        }
    }
    if(selection==AUTO_EQ_ROUTE && m.deviceEqSnapshot.automatic==null)Text(
        if(android.os.Build.VERSION.SDK_INT<33)stringResource(R.string.ui_automatic_media_routing_requires_android_13_select_an_attached)
        else stringResource(R.string.ui_no_single_recognized_media_route_default_eq_is_active_you_can),
        color=Muted,fontSize=12.sp)
    if(selection!=AUTO_EQ_ROUTE && selection!=DEFAULT_EQ_ROUTE && active==null)
        Text(stringResource(R.string.ui_selected_output_is_disconnected_default_eq_is_active),color=Muted,fontSize=12.sp)
    if(active?.shared==true)Text(stringResource(R.string.ui_android_did_not_expose_a_stable_device_identifier_similar_outp),color=Muted,fontSize=12.sp)
    if(active!=null && active.key in m.deviceEqProfiles)
        GlassActionButton(onClick=m::resetDeviceEq){Text(stringResource(R.string.ui_forget_this_device_eq))}
    Text(stringResource(R.string.ui_only_eq_enablement_preset_and_bands_are_device_specific_balanc),color=Muted,fontSize=12.sp)
}

@Composable
internal fun SoundSwitch(title:String,detail:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp)) {
            Text(title,color=Ink,fontSize=15.sp)
            Text(detail,color=Muted,fontSize=12.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange)
    }
}
