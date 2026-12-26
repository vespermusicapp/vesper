package `in`.nishantapps.vesper.ui.player

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.ActiveAudioQuality
import `in`.nishantapps.vesper.playback.audio.*
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.localization.uiText
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*
import kotlinx.coroutines.delay

@Composable
internal fun EqualizerRoom(m:RoomModel,onBack:()->Unit) {
    val audio=m.soundSettings
    val format by ActiveAudioQuality.current.collectAsState()
    val rate=format?.sampleRateHz?.takeIf{it in 8000..384000} ?: 48000
    var selected by remember { mutableIntStateOf(0) }
    var profileDetails by remember { mutableStateOf(false) }
    val shape=audio.parametric
    val frequencies=if(shape.enabled)shape.frequencies else eqFrequencies
    LaunchedEffect(Unit){while(true){m.refreshDeviceEq();delay(2000)}}
    fun updateGain(index:Int,gain:Int) {
        val current=m.soundSettings
        m.updateSoundSettings(current.copy(preset=EqPreset.CUSTOM,
            bands=current.bands.toMutableList().apply{this[index]=gain.coerceIn(-6,6)}))
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            GlassActionButton(onClick=onBack){Icon(RecordIcons.Back,stringResource(R.string.ui_back),tint=Ink,modifier=Modifier.size(20.dp))}
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text(stringResource(R.string.ui_eq_room),fontSize=24.sp,fontWeight=FontWeight.SemiBold,color=Ink)
                Text(m.activeDeviceEq?.label ?: stringResource(R.string.ui_default_eq),color=Muted,fontSize=12.sp)
            }
            LiquidGlassSwitch(checked=audio.equalizer,onCheckedChange={m.updateSoundSettings(m.soundSettings.copy(equalizer=it))})
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            EqPreset.entries.forEach { preset ->
                GlassChoiceChip(selected=audio.preset==preset,onClick={
                    val current=m.soundSettings
                    m.updateSoundSettings(if(preset==EqPreset.CUSTOM)current.copy(preset=preset)
                        else current.copy(equalizer=true,preset=preset,bands=preset.bands,
                            parametric=ParametricEq(enabled=current.parametric.enabled)))
                },label={Text(uiText(preset.label))})
            }
        }
        Column(Modifier.fillMaxWidth().glass(24,1.25f).padding(12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_eq_response),color=Ink,fontSize=14.sp,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f))
                Text(if(!audio.equalizer)stringResource(R.string.ui_off) else if(format?.sampleRateHz!=null)stringResource(R.string.ui_eq_rate,rate/1000f) else stringResource(R.string.ui_eq_reference_rate),color=Muted,fontSize=11.sp)
            }
            EqResponseChart(audio,rate,selected,{selected=it},::updateGain)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                frequencies.forEachIndexed { index,hz ->
                    GlassChoiceChip(selected==index,onClick={selected=index},
                        modifier=Modifier.weight(1f),label={Column(horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(eqFrequencyLabel(hz),fontSize=10.sp,maxLines=1)
                            Text(signedDb(audio.bands[index]),fontSize=10.sp,maxLines=1)
                        }})
                }
            }
            Text(stringResource(R.string.ui_eq_relative_response),color=Muted,fontSize=11.sp)
        }
        Column(Modifier.fillMaxWidth().glass(22).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.ui_eq_selected_band,selected+1),color=Ink,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f))
                Text(stringResource(R.string.ui_eq_band_gain,audio.bands[selected]),color=Accent,fontSize=13.sp)
            }
            GlassSlider(value=audio.bands[selected].toFloat(),onValueChange={updateGain(selected,it.roundToInt())},
                valueRange=-6f..6f,steps=11,description=stringResource(R.string.ui_eq_gain))
            if(shape.enabled) {
                Text(stringResource(R.string.ui_eq_band_frequency,frequencies[selected]),color=Ink,fontSize=13.sp)
                GlassSlider(value=ln(frequencies[selected].toFloat()),onValueChange={v->
                    val current=m.soundSettings
                    m.updateSoundSettings(current.copy(preset=EqPreset.CUSTOM,parametric=current.parametric.copy(
                        frequencies=current.parametric.frequencies.toMutableList().apply{this[selected]=exp(v).roundToInt().coerceIn(20,20000)})))
                },valueRange=ln(20f)..ln(20000f),description=stringResource(R.string.ui_eq_frequency))
                Text(stringResource(R.string.ui_eq_band_q,shape.qHundredths[selected]/100f),color=Ink,fontSize=13.sp)
                GlassSlider(value=ln(shape.qHundredths[selected].toFloat()),onValueChange={v->
                    val current=m.soundSettings
                    m.updateSoundSettings(current.copy(preset=EqPreset.CUSTOM,parametric=current.parametric.copy(
                        qHundredths=current.parametric.qHundredths.toMutableList().apply{this[selected]=exp(v).roundToInt().coerceIn(30,1000)})))
                },valueRange=ln(30f)..ln(1000f),description=stringResource(R.string.ui_eq_bandwidth))
            }
        }
        if(shape.enabled) Column(Modifier.fillMaxWidth().glass(22).padding(14.dp)) {
            Text(stringResource(R.string.ui_eq_preamp,shape.preampDb),color=Ink,fontSize=14.sp)
            GlassSlider(value=shape.preampDb.toFloat(),onValueChange={v->
                val current=m.soundSettings
                m.updateSoundSettings(current.copy(parametric=current.parametric.copy(preampDb=v.roundToInt().coerceIn(-12,0))))
            },valueRange=-12f..0f,steps=11,description=stringResource(R.string.ui_eq_preamp_label))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            EqQuickControl(stringResource(R.string.ui_parametric_eq),shape.enabled,Modifier.weight(1f)) { on ->
                val current=m.soundSettings
                m.updateSoundSettings(current.copy(parametric=current.parametric.copy(enabled=on),preset=EqPreset.CUSTOM))
            }
            EqQuickControl(stringResource(R.string.ui_eq_leveling),audio.normalization,Modifier.weight(1f)) {
                m.updateSoundSettings(m.soundSettings.copy(normalization=it))
            }
            EqQuickControl(stringResource(R.string.ui_eq_profiles),m.deviceEqEnabled,Modifier.weight(1f),m::enableDeviceEq)
        }
        if(audio.normalization) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            LevelingTarget.entries.forEach { target->
                GlassChoiceChip(selected=audio.levelingTarget==target,onClick={m.updateSoundSettings(m.soundSettings.copy(levelingTarget=target))},
                    modifier=Modifier.weight(1f),label={Text(uiText(target.label),fontSize=12.sp)})
            }
        }
        if(m.deviceEqEnabled) {
            GlassActionButton(onClick={profileDetails=!profileDetails},modifier=Modifier.fillMaxWidth()){
                Text(stringResource(R.string.ui_eq_manage_profiles),Modifier.weight(1f))
                Icon(RecordIcons.Chevron,null,tint=Ink)
            }
            if(profileDetails)DeviceEqualizerOptions(m)
        }
        GlassActionButton(onClick={
            val current=m.soundSettings
            m.updateSoundSettings(current.copy(preset=EqPreset.FLAT,bands=EqPreset.FLAT.bands,
                parametric=ParametricEq(enabled=current.parametric.enabled)))
        },modifier=Modifier.fillMaxWidth()) { Text(stringResource(R.string.ui_eq_reset_curve)) }
    }
}

@Composable
private fun EqQuickControl(label:String,checked:Boolean,modifier:Modifier,onChange:(Boolean)->Unit) {
    Column(modifier.glass(20,if(checked)1.35f else .75f).padding(horizontal=5.dp,vertical=12.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(label,color=if(checked)Accent else Ink,fontSize=11.sp,maxLines=2,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange)
    }
}

private fun eqFrequencyLabel(hz:Int):String =
    if(hz>=1000 && hz%1000==0) (hz/1000).toString()+"k" else if(hz>=1000)
        String.format(java.util.Locale.getDefault(),"%.1fk",hz/1000f) else hz.toString()
private fun signedDb(gain:Int)=if(gain>0)"+$gain dB" else "$gain dB"
private fun frequencyX(hz:Int)= (ln(hz.coerceIn(20,20000)/20.0)/ln(1000.0)).toFloat()

@Composable
private fun EqResponseChart(audio:AudioPreferences,rate:Int,selected:Int,onSelect:(Int)->Unit,onGain:(Int,Int)->Unit) {
    val frequencies=if(audio.parametric.enabled)audio.parametric.frequencies else eqFrequencies
    val range=max(12,audio.bands.sumOf{abs(it)}).toFloat()
    val nodes=frequencies.map(::frequencyX)
    val accent=Accent
    val latestNodes by rememberUpdatedState(nodes)
    val latestAudio by rememberUpdatedState(audio)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestGain by rememberUpdatedState(onGain)
    val latestRange by rememberUpdatedState(range)
    val latestSelected by rememberUpdatedState(selected)
    fun nearest(x:Float):Int=latestNodes.indices.minWithOrNull(compareBy<Int>{abs(latestNodes[it]-x)}.thenBy{if(it==latestSelected)0 else 1}) ?: 0

    val end=frequencyX(min(20000,(rate*.49).toInt()))
    val curve=remember(audio.equalizer,audio.bands,audio.parametric,rate) {
        List(161){i->
            val t=i/160f*end
            t to eqResponseDb(audio,20*1000.0.pow(t.toDouble()),rate).toFloat()
        }
    }
    Canvas(Modifier.fillMaxWidth().height(190.dp)
        .pointerInput(Unit) {
            detectTapGestures { position->
                val inset=12.dp.toPx()
                latestSelect(nearest(((position.x-inset)/(size.width-2*inset).coerceAtLeast(1f)).coerceIn(0f,1f)))
            }
        }
        .pointerInput(Unit) {
            var band=0
            var gain=0f
            var dragRange=12f
            detectDragGestures(onDragStart={point->
                val inset=12.dp.toPx()
                band=nearest(((point.x-inset)/(size.width-2*inset).coerceAtLeast(1f)).coerceIn(0f,1f))
                gain=latestAudio.bands[band].toFloat()
                dragRange=latestRange
                latestSelect(band)
            }) { change,drag ->
                change.consume()
                if(latestAudio.equalizer) {
                    gain=(gain-drag.y*2*dragRange/(size.height-24.dp.toPx()).coerceAtLeast(1f)).coerceIn(-6f,6f)
                    val value=gain.roundToInt()
                    if(value!=latestAudio.bands[band])latestGain(band,value)
                }
            }
        }) {
        val inset=12.dp.toPx()
        val width=(size.width-2*inset).coerceAtLeast(1f)
        val height=(size.height-2*inset).coerceAtLeast(1f)
        fun x(t:Float)=inset+t*width
        fun y(db:Float)=inset+(range-db.coerceIn(-range,range))/(2*range)*height
        val zero=y(0f)
        for(step in -2..2)drawLine(Ink.copy(alpha=if(step==0).25f else .075f),
            Offset(inset,y(step*range/2)),Offset(size.width-inset,y(step*range/2)),strokeWidth=1.dp.toPx())
        for(hz in listOf(20,50,100,200,500,1000,2000,5000,10000,20000)){
            val xx=x(frequencyX(hz))
            drawLine(Ink.copy(alpha=.06f),Offset(xx,inset),Offset(xx,size.height-inset),strokeWidth=1.dp.toPx())
        }
        val line=Path()
        val area=Path()
        val color=if(audio.equalizer)accent else Muted
        curve.forEachIndexed{i,(t,db)->
            val point=Offset(x(t),y(db))
            if(i==0){line.moveTo(point.x,point.y);area.moveTo(point.x,zero);area.lineTo(point.x,point.y)}
            else{line.lineTo(point.x,point.y);area.lineTo(point.x,point.y)}
        }
        area.lineTo(x(end),zero);area.close()
        drawPath(area,Brush.verticalGradient(listOf(color.copy(alpha=.30f),color.copy(alpha=.04f)),startY=inset,endY=size.height-inset))
        drawPath(line,color,style=androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(),cap=StrokeCap.Round))
        nodes.forEachIndexed { i,t ->
            val point=Offset(x(t),y(audio.bands[i].toFloat()))
            val nodeColor=if(audio.equalizer && t<=end)accent else Muted
            drawLine(nodeColor.copy(alpha=.25f),point,Offset(point.x,size.height-inset),strokeWidth=1.dp.toPx())
            if(i==selected)drawCircle(nodeColor.copy(alpha=.20f),11.dp.toPx(),point)
            drawCircle(Night,6.dp.toPx(),point)
            drawCircle(nodeColor,4.dp.toPx(),point)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        listOf("20 Hz","200","2k","20k").forEach{Text(it,color=Muted,fontSize=10.sp)}
    }
}
