package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.localization.*
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private tailrec fun Context.findActivity():Activity?=when(this) {
    is Activity->this
    is ContextWrapper->if(baseContext===this)null else baseContext.findActivity()
    else->null
}

@Composable
internal fun LanguagePicker(asPage:Boolean=false,onClose:()->Unit) {
    val context=LocalContext.current
    val current=remember(context){AppLanguages.selected(context)}
    var choice by rememberSaveable(current){mutableStateOf(current)}
    val activity=context.findActivity()
    val changed=choice!=current
    Column(
        Modifier.fillMaxWidth().then(if(asPage)Modifier.fillMaxHeight() else Modifier
            .verticalScroll(rememberScrollState()).padding(20.dp)),
        verticalArrangement=Arrangement.spacedBy(16.dp)
    ) {
        if(!asPage)Text(stringResource(R.string.ui_app_language),color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold)
        Column(
            Modifier.fillMaxWidth().then(if(asPage)Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier),
            verticalArrangement=Arrangement.spacedBy(18.dp)
        ) {
            Text(stringResource(R.string.ui_language_changes_apply_to_the_interface_not_song_titles_or_lyrics),
                color=Muted,fontSize=13.sp,lineHeight=19.sp)
            Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                LanguageOption(AppLanguage.SYSTEM,current,choice==AppLanguage.SYSTEM){choice=AppLanguage.SYSTEM}
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.ui_available_languages),color=Muted,fontSize=12.sp,
                    fontWeight=FontWeight.Medium,modifier=Modifier.padding(horizontal=10.dp,vertical=4.dp))
                AppLanguage.entries.filter{it!=AppLanguage.SYSTEM}.forEach { language ->
                    LanguageOption(language,current,choice==language){choice=language}
                }
            }
            Text(stringResource(R.string.ui_some_screens_may_still_appear_in_english),
                color=Muted,fontSize=12.sp,lineHeight=17.sp,modifier=Modifier.padding(horizontal=10.dp))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(!asPage)GlassActionButton(onClose,Modifier.weight(1f)){Text(stringResource(R.string.ui_cancel))}
            GlassActionButton(
                onClick={
                    activity?.let {
                        onClose()
                        AppLanguages.apply(it,choice)
                    }
                },
                modifier=Modifier.weight(1f),enabled=changed && activity!=null
            ) {
                Icon(RecordIcons.Done,null,Modifier.size(20.dp),tint=if(changed)Accent else Muted)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_apply),color=if(changed)Accent else Muted,fontWeight=FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun LanguageOption(language:AppLanguage,current:AppLanguage,chosen:Boolean,onClick:()->Unit) {
    val name=if(language==AppLanguage.SYSTEM)stringResource(R.string.ui_system_default) else language.nativeName
    val glyph=when(language) {
        AppLanguage.SYSTEM -> null
        AppLanguage.ENGLISH -> "A"
        AppLanguage.HINDI,AppLanguage.MARATHI -> "अ"
        AppLanguage.SPANISH -> "Ñ"
    }
    val shape=RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().heightIn(min=62.dp).clip(shape)
        .background(if(chosen)Accent.copy(alpha=.11f) else Ink.copy(alpha=.025f))
        .selectable(selected=chosen,role=Role.RadioButton,onClick=onClick)
        .padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
            .background(if(chosen)Accent.copy(alpha=.16f) else Ink.copy(alpha=.07f)),
            contentAlignment=Alignment.Center) {
            if(glyph==null)Icon(RecordIcons.Language,null,Modifier.size(21.dp),tint=if(chosen)Accent else Muted)
            else Text(glyph,color=if(chosen)Accent else Ink,fontSize=21.sp,fontWeight=FontWeight.Medium,fontFamily=FontFamily.SansSerif)
        }
        Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(name,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium,fontFamily=FontFamily.SansSerif)
            if(language==current)Text(stringResource(R.string.ui_current_language),color=Accent,fontSize=11.sp)
        }
        if(chosen)Icon(RecordIcons.QualityCheck,stringResource(R.string.ui_selected),Modifier.size(22.dp),tint=Accent)
    }
}
