package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.ui.localization.uiText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.playback.audio.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.math.ln
import kotlin.math.exp
import kotlinx.coroutines.delay

@Composable
internal fun PlaybackOptions(m: RoomModel,onChoosePreset:()->Unit) {
    val audio=m.soundSettings
    LaunchedEffect(Unit){while(true){m.refreshDeviceEq();delay(2000)}}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Text(stringResource(R.string.ui_streaming_quality),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            QualityPreference.entries.forEach { q ->
                GlassChoiceChip(selected=audio.quality==q,onClick={m.updateSoundSettings(audio.copy(quality=q))},
                    label={Text(uiText(q.label),fontSize=12.sp)},modifier=Modifier.weight(1f))
            }
        }
        Text(stringResource(R.string.ui_automatic_uses_data_saver_on_metered_networks_quality_applies),color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        DeviceEqualizerOptions(m)
        SoundSwitch(stringResource(R.string.ui_equalizer),stringResource(R.string.ui_five_band_tone_adjustment),audio.equalizer) {
            m.updateSoundSettings(audio.copy(equalizer=it))
        }
        if(audio.equalizer) {
            SoundSwitch(stringResource(R.string.ui_parametric_eq),stringResource(R.string.ui_parametric_eq_detail),audio.parametric.enabled) {
                m.updateSoundSettings(audio.copy(preset=EqPreset.CUSTOM,parametric=audio.parametric.copy(enabled=it)))
            }
            if(audio.parametric.enabled) {
                ParametricEqOptions(audio,m::updateSoundSettings)
            } else {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_preset),Modifier.weight(1f),color=Muted)
                GlassActionButton(onClick=onChoosePreset) { Text(uiText(audio.preset.label)) }
            }
            eqFrequencies.forEachIndexed { i,hz ->
                val gain=audio.bands.getOrElse(i){0}
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(if(hz>=1000)stringResource(R.string.ui_value_khz , (hz/1000).toString()) else stringResource(R.string.ui_value_hz , (hz).toString()),Modifier.width(63.dp),fontSize=12.sp,color=Muted)
                    GlassSlider(value=gain.toFloat(),onValueChange={v->
                        m.updateSoundSettings(audio.copy(preset=EqPreset.CUSTOM,bands=audio.bands.toMutableList().apply { this[i]=v.toInt() }))
                    },modifier=Modifier.weight(1f),valueRange=-6f..6f,steps=11,description=stringResource(R.string.ui_equalizer_value_hz , (hz).toString()))
                    Text(stringResource(R.string.ui_valuevalue_db , (if(gain>0)"+" else "").toString(), (gain).toString()),Modifier.width(48.dp),fontSize=11.sp,color=Muted)
                }
            }
            }
            Text(stringResource(R.string.ui_automatic_headroom_prevents_excessive_gain),color=Muted,fontSize=11.sp)
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text(stringResource(R.string.ui_stereo_balance),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        val (left,right)=stereoGains(audio.balance)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(R.string.ui_l_value , ((left*100).roundToInt()).toString()),color=Ink,fontSize=13.sp)
            Text(if(audio.balance==0)stringResource(R.string.ui_centered) else if(audio.balance<0)stringResource(R.string.ui_left) else stringResource(R.string.ui_right),color=Muted,fontSize=12.sp)
            Text(stringResource(R.string.ui_r_value , ((right*100).roundToInt()).toString()),color=Ink,fontSize=13.sp)
        }
        GlassSlider(value=audio.balance.toFloat(),onValueChange={m.updateSoundSettings(audio.copy(balance=it.roundToInt()))},
            valueRange=-100f..100f,description=stringResource(R.string.ui_stereo_balance))
        GlassActionButton(onClick={m.updateSoundSettings(audio.copy(balance=0))},enabled=audio.balance!=0,
            modifier=Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.ui_center_balance)) }
        Text(stringResource(R.string.ui_adjusts_vesper_s_stereo_output_only_mono_audio_and_multichanne),color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        SoundSwitch(stringResource(R.string.ui_volume_normalization),stringResource(R.string.ui_balances_loudness_with_slow_silence_gated_attenuation),audio.normalization) {
            m.updateSoundSettings(audio.copy(normalization=it))
        }
        if(audio.normalization) {
            Text(stringResource(R.string.ui_normalization_strength),color=Ink,fontSize=14.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                LevelingTarget.entries.forEach { target ->
                    GlassChoiceChip(selected=audio.levelingTarget==target,
                        onClick={m.updateSoundSettings(audio.copy(levelingTarget=target))},
                        label={Text(uiText(target.label),fontSize=12.sp)},modifier=Modifier.weight(1f))
                }
            }
            Text(stringResource(R.string.ui_never_boosts_quiet_audio_slow_gain_changes_preserve_dynamics_l),color=Muted,fontSize=12.sp)
        }
        SoundSwitch(stringResource(R.string.ui_skip_silence),stringResource(R.string.ui_skip_silent_portions_of_decoded_audio),audio.skipSilence) {
            m.updateSoundSettings(audio.copy(skipSilence=it))
        }
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text(stringResource(R.string.ui_crossfade),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium)
        Text(if(audio.crossfadeSeconds<=0)stringResource(R.string.ui_off_gapless_playlist_mode)
            else if(audio.adaptiveCrossfade)stringResource(R.string.ui_adaptive_up_to_values , (audio.crossfadeSeconds).toString())
            else stringResource(R.string.ui_fades_values_into_the_next_track , (audio.crossfadeSeconds).toString()),color=Muted,fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(0,3,6,9,12).forEach { seconds ->
                GlassChoiceChip(selected=audio.crossfadeSeconds==seconds,onClick={m.updateSoundSettings(audio.copy(crossfadeSeconds=seconds))},
                    label={Text(if(seconds==0)stringResource(R.string.ui_off) else stringResource(R.string.ui_values , (seconds).toString()),fontSize=12.sp)},modifier=Modifier.weight(1f))
            }
        }
        if(audio.crossfadeSeconds>0)SoundSwitch(stringResource(R.string.ui_adaptive_crossfade),stringResource(R.string.ui_analyze_available_audio_edges_and_choose_a_shorter_or_longer_t),audio.adaptiveCrossfade) {
            m.updateSoundSettings(audio.copy(adaptiveCrossfade=it))
        }
        if(audio.adaptiveCrossfade && audio.crossfadeSeconds>0)Text(stringResource(R.string.ui_local_and_downloaded_audio_can_be_analyzed_unavailable_analysi),color=Muted,fontSize=12.sp)
        Text(stringResource(R.string.ui_gapless_mode_preloads_the_next_track_and_preserves_supported_e),color=Muted,fontSize=12.sp)
        HorizontalDivider(color=Ink.copy(alpha=.08f))
        Text(stringResource(R.string.ui_playback_speed_value , ("%.2f".format(m.playbackSpeed)).toString()),color=Ink)
        GlassSlider(value=m.playbackSpeed,onValueChange={m.setAudioSettings(it,m.playbackPitch)},valueRange=.5f..2f,steps=5,description=stringResource(R.string.ui_playback_speed))
        Text(stringResource(R.string.ui_pitch_value , ("%.2f".format(m.playbackPitch)).toString()),color=Ink)
        GlassSlider(value=m.playbackPitch,onValueChange={m.setAudioSettings(m.playbackSpeed,it)},valueRange=.75f..1.25f,steps=3,description=stringResource(R.string.ui_pitch))
        GlassActionButton(onClick={m.setAudioSettings(1f,1f);m.updateSoundSettings(AudioPreferences())}) { Text(if(m.activeDeviceEq!=null)stringResource(R.string.ui_reset_audio_current_eq) else stringResource(R.string.ui_reset_audio_settings)) }
        if(FeatureFlags.SLEEP_TIMER) {
            HorizontalDivider(color=Ink.copy(alpha=.08f))
            Text(stringResource(R.string.ui_sleep_timer),color=Ink,fontSize=17.sp)
            Text(if(m.sleepSeconds>0) stringResource(R.string.ui_valuem_values_remaining , (m.sleepSeconds/60).toString(), (m.sleepSeconds%60).toString()) else stringResource(R.string.ui_off),color=Muted,fontSize=13.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(15,30,60).forEach { minutes ->
                    GlassActionButton(onClick={m.startSleepTimer(minutes)},modifier=Modifier.weight(1f)) { Text(stringResource(R.string.ui_valuem , (minutes).toString())) }
                }
            }
            if(m.sleepSeconds>0) GlassActionButton(onClick={m.startSleepTimer(0)}) { Text(stringResource(R.string.ui_cancel_timer)) }
        }
    }
}

@Composable
private fun ParametricEqOptions(audio:AudioPreferences,onChange:(AudioPreferences)->Unit) {
    val shape=audio.parametric
    var selected by remember { mutableIntStateOf(0) }
    val frequency=shape.frequencies[selected]
    val gain=audio.bands[selected]
    val q=shape.qHundredths[selected]
    fun update(shape:ParametricEq=audio.parametric,bands:List<Int> = audio.bands) {
        onChange(audio.copy(preset=EqPreset.CUSTOM,parametric=shape,bands=bands))
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        (0..4).forEach { index ->
            GlassChoiceChip(selected=selected==index,onClick={selected=index},
                label={Text((index+1).toString(),fontSize=12.sp)},modifier=Modifier.weight(1f))
        }
    }
    Text(stringResource(R.string.ui_eq_band_frequency,frequency),color=Ink,fontSize=13.sp)
    GlassSlider(value=ln(frequency.toFloat()),onValueChange={v->
        update(shape.copy(frequencies=shape.frequencies.toMutableList().apply{this[selected]=exp(v).roundToInt().coerceIn(20,20000)}))
    },valueRange=ln(20f)..ln(20000f),description=stringResource(R.string.ui_eq_frequency))
    Text(stringResource(R.string.ui_eq_band_gain,gain),color=Ink,fontSize=13.sp)
    GlassSlider(value=gain.toFloat(),onValueChange={v->
        update(bands=audio.bands.toMutableList().apply{this[selected]=v.roundToInt().coerceIn(-6,6)})
    },valueRange=-6f..6f,steps=11,description=stringResource(R.string.ui_eq_gain))
    Text(stringResource(R.string.ui_eq_band_q,q/100f),color=Ink,fontSize=13.sp)
    GlassSlider(value=ln(q.toFloat()),onValueChange={v->
        update(shape.copy(qHundredths=shape.qHundredths.toMutableList().apply{this[selected]=exp(v).roundToInt().coerceIn(30,1000)}))
    },valueRange=ln(30f)..ln(1000f),description=stringResource(R.string.ui_eq_bandwidth))
    Text(stringResource(R.string.ui_eq_preamp,shape.preampDb),color=Ink,fontSize=13.sp)
    GlassSlider(value=shape.preampDb.toFloat(),onValueChange={v->
        update(shape.copy(preampDb=v.roundToInt().coerceIn(-12,0)))
    },valueRange=-12f..0f,steps=11,description=stringResource(R.string.ui_eq_preamp_label))
    GlassActionButton(onClick={update(ParametricEq(enabled=true),EqPreset.FLAT.bands)}) {
        Text(stringResource(R.string.ui_eq_reset_parametric))
    }
    Text(stringResource(R.string.ui_eq_parametric_headroom),color=Muted,fontSize=11.sp)
}

@Composable
private fun DeviceEqualizerOptions(m:RoomModel) {
    SoundSwitch(stringResource(R.string.ui_per_device_equalizer),stringResource(R.string.ui_remember_eq_separately_for_your_audio_outputs),m.deviceEqEnabled,m::enableDeviceEq)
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
private fun SoundSwitch(title:String,detail:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp)) {
            Text(title,color=Ink,fontSize=15.sp)
            Text(detail,color=Muted,fontSize=12.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange)
    }
}
