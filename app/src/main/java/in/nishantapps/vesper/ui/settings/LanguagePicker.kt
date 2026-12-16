package `in`.nishantapps.vesper.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.localization.*

private tailrec fun Context.findActivity():Activity?=when(this) {
    is Activity->this
    is ContextWrapper->if(baseContext===this)null else baseContext.findActivity()
    else->null
}

@Composable
internal fun LanguagePicker(onClose:()->Unit) {
    val context=LocalContext.current
    val current=remember(context){AppLanguages.selected(context)}
    var choice by remember{mutableStateOf(current)}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text(uiText("App language"),color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold)
        Text(uiText("Language changes apply to the interface, not song titles or lyrics."),color=Muted,fontSize=13.sp)
        AppLanguage.entries.forEach { language ->
            Row(Modifier.fillMaxWidth().clickable{choice=language}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if(language==AppLanguage.SYSTEM)uiText(language.nativeName) else language.nativeName,
                    Modifier.weight(1f),color=Ink,fontSize=17.sp,fontFamily=FontFamily.SansSerif)
                RadioButton(selected=choice==language,onClick={choice=language})
            }
            HorizontalDivider(color=Ink.copy(alpha=.06f))
        }
        Text(uiText("Some screens may still appear in English."),color=Muted,fontSize=12.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassActionButton(onClose,Modifier.weight(1f)){Text(uiText("Cancel"))}
            GlassActionButton({
                context.findActivity()?.let { activity ->
                    onClose()
                    AppLanguages.apply(activity,choice)
                }
            },Modifier.weight(1f),enabled=choice!=current && context.findActivity()!=null){Text(uiText("Apply"))}
        }
    }
}
