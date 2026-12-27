package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.localization.uiText


import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import `in`.nishantapps.vesper.data.fonts.*
import `in`.nishantapps.vesper.ui.components.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun GoogleFontPicker(asPage:Boolean=false) {
    val context=LocalContext.current.applicationContext
    val active by GoogleFontStore.active.collectAsState()
    var catalog by remember{mutableStateOf<FontCatalog?>(null)}
    var query by remember{mutableStateOf("")}
    var pending by remember{mutableStateOf<FontReview?>(null)}
    var showCurrentLicense by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var refreshing by remember{mutableStateOf(false)}
    var refreshNotice by remember{mutableStateOf<String?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    fun run(message:String,action:suspend ()->Unit) {
        if(busy)return
        busy=true;error=null
        scope.launch{
            try {action()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=message}
            finally{busy=false}
        }
    }
    suspend fun refresh(force:Boolean=false) {
        refreshing=true;refreshNotice=null
        try {catalog=GoogleFontStore.refreshCatalog(context,force)}
        catch(e:CancellationException){throw e}
        catch(e:Exception){refreshNotice="Couldn't refresh. Showing the saved catalog."}
        finally{refreshing=false}
    }
    LaunchedEffect(Unit) {
        refreshing=true
        try {catalog=GoogleFontStore.catalog(context);refresh()}
        catch(e:CancellationException){throw e}
        catch(e:Exception){error=appText(R.string.ui_couldn_t_load_the_font_catalog)}
        finally{refreshing=false}
    }
    val review=pending
    val installedLicense=active.takeIf{showCurrentLicense}
    Column(Modifier.fillMaxWidth().then(if(asPage)Modifier.fillMaxHeight() else Modifier).padding(horizontal=if(asPage)0.dp else 20.dp).padding(bottom=20.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(review!=null || installedLicense!=null) {
            Text(uiText(if(review!=null)stringResource(R.string.ui_review_font_license) else stringResource(R.string.ui_font_license)),color=Ink,fontSize=25.sp,fontWeight=FontWeight.SemiBold)
            Text(review?.family ?: installedLicense!!.name,color=Ink,fontSize=18.sp,fontWeight=FontWeight.Medium)
            val licenseName=review?.licenseName ?: installedLicense!!.licenseName
            Text(when(licenseName){"OFL"->stringResource(R.string.ui_sil_open_font_license);"APACHE2"->stringResource(R.string.ui_apache_license_2_0);"UFL"->stringResource(R.string.ui_ubuntu_font_license);else->licenseName},color=Muted,fontSize=13.sp)
            if(review!=null)Text(stringResource(R.string.ui_read_the_complete_license_below_no_font_files_are_downloaded_until_you_accept),
                color=Muted,fontSize=13.sp)
            Text(review?.licenseText ?: installedLicense!!.license,
                Modifier.fillMaxWidth().weight(1f,fill=asPage).then(if(asPage)Modifier else Modifier.heightIn(max=310.dp)).verticalScroll(rememberScrollState()).padding(4.dp),
                color=Ink,fontSize=13.sp,lineHeight=19.sp,fontFamily=FontFamily.SansSerif)
            error?.let{Text(it,color=Muted,fontSize=13.sp)}
            if(review!=null) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    GlassActionButton({pending=null;error=null},Modifier.weight(1f),enabled=!busy){Text(stringResource(R.string.ui_decline))}
                    GlassActionButton({run("Couldn't install the font. Your current font is unchanged."){
                        GoogleFontStore.acceptAndInstall(context,review,review.licenseHash);pending=null
                    }},Modifier.weight(1.5f),enabled=!busy){Text(uiText(if(busy)stringResource(R.string.ui_downloading) else stringResource(R.string.ui_accept_download)))}
                }
            } else GlassActionButton({showCurrentLicense=false},Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_back))}
        } else {
            if(!asPage)Text(stringResource(R.string.ui_app_font),color=Ink,fontSize=30.sp,fontWeight=FontWeight.SemiBold)
            Column(Modifier.fillMaxWidth().glass(20).padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(active?.name ?: stringResource(R.string.ui_system_default),color=Muted,fontSize=12.sp)
                Text(stringResource(R.string.ui_music_for_the_moment),color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold)
                Text(stringResource(R.string.ui_your_music_your_way_123),color=Muted,fontSize=15.sp)
                if(active!=null)GlassActionButton({showCurrentLicense=true},enabled=!busy){Text(stringResource(R.string.ui_view_accepted_license))}
            }
            GlassTextField(query,{query=it.take(100)},Modifier.fillMaxWidth(),singleLine=true,
                placeholder={Text(stringResource(R.string.ui_search_google_fonts))},leadingIcon={Icon(SettingsIcons.Search,null,tint=Muted)})
            if(active!=null)GlassActionButton({run("Couldn't reset the font."){GoogleFontStore.reset(context)}},Modifier.fillMaxWidth(),enabled=!busy){Text(stringResource(R.string.ui_use_system_default))}
            error?.let{Text(it,color=Muted,fontSize=13.sp)}
            val names=remember(catalog,query){catalog?.names.orEmpty().filter{it.contains(query.trim(),ignoreCase=true)}}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(if(catalog==null)stringResource(R.string.ui_loading_catalog) else if(refreshing)stringResource(R.string.ui_refreshing_catalog) else stringResource(R.string.ui_value_of_value_fonts , (names.size).toString(), (catalog!!.names.size).toString()),
                    Modifier.weight(1f),color=Muted,fontSize=12.sp)
                GlassActionButton({scope.launch{refresh(true)}},enabled=!busy && !refreshing){Text(stringResource(R.string.ui_refresh))}
            }
            refreshNotice?.let{Text(it,color=Muted,fontSize=12.sp)}
            LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=asPage).then(if(asPage)Modifier else Modifier.heightIn(max=330.dp))) {
                items(names,key={it}){name->
                    Row(Modifier.fillMaxWidth().clickable(enabled=!busy && !refreshing && name!=active?.name){
                        run("Couldn't find compatible font files or a license. No font was downloaded."){
                            pending=GoogleFontStore.review(context,name,checkNotNull(catalog))
                        }
                    }.padding(vertical=14.dp,horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(name,Modifier.weight(1f),color=Ink,fontSize=16.sp,fontFamily=FontFamily.SansSerif)
                        Icon(if(name==active?.name)RecordIcons.Done else SettingsIcons.Chevron,
                            if(name==active?.name)stringResource(R.string.ui_selected) else null,tint=Muted,modifier=Modifier.size(20.dp))
                    }
                    HorizontalDivider(color=Ink.copy(alpha=.05f))
                }
            }
        }
    }
}
