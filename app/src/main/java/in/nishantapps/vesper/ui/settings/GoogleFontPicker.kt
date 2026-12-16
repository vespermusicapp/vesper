package `in`.nishantapps.vesper.ui.settings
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
internal fun GoogleFontPicker() {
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
        catch(e:Exception){error="Couldn't load the font catalog."}
        finally{refreshing=false}
    }
    val review=pending
    val installedLicense=active.takeIf{showCurrentLicense}
    Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=20.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(review!=null || installedLicense!=null) {
            Text(uiText(if(review!=null)"Review font license" else "Font license"),color=Ink,fontSize=25.sp,fontWeight=FontWeight.SemiBold)
            Text(review?.family ?: installedLicense!!.name,color=Ink,fontSize=18.sp,fontWeight=FontWeight.Medium)
            val licenseName=review?.licenseName ?: installedLicense!!.licenseName
            Text(when(licenseName){"OFL"->"SIL Open Font License";"APACHE2"->"Apache License 2.0";"UFL"->"Ubuntu Font License";else->licenseName},color=Muted,fontSize=13.sp)
            if(review!=null)Text(uiText("Read the complete license below. No font files are downloaded until you accept."),
                color=Muted,fontSize=13.sp)
            Text(review?.licenseText ?: installedLicense!!.license,
                Modifier.fillMaxWidth().weight(1f,fill=false).heightIn(max=310.dp).verticalScroll(rememberScrollState()).padding(4.dp),
                color=Ink,fontSize=13.sp,lineHeight=19.sp,fontFamily=FontFamily.SansSerif)
            error?.let{Text(it,color=Muted,fontSize=13.sp)}
            if(review!=null) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    GlassActionButton({pending=null;error=null},Modifier.weight(1f),enabled=!busy){Text(uiText("Decline"))}
                    GlassActionButton({run("Couldn't install the font. Your current font is unchanged."){
                        GoogleFontStore.acceptAndInstall(context,review,review.licenseHash);pending=null
                    }},Modifier.weight(1.5f),enabled=!busy){Text(uiText(if(busy)"Downloading…" else "Accept & download"))}
                }
            } else GlassActionButton({showCurrentLicense=false},Modifier.fillMaxWidth()){Text(uiText("Back"))}
        } else {
            Text(uiText("App font"),color=Ink,fontSize=30.sp,fontWeight=FontWeight.SemiBold)
            Column(Modifier.fillMaxWidth().glass(20).padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(active?.name ?: uiText("System default"),color=Muted,fontSize=12.sp)
                Text("Music for the moment.",color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold)
                Text("Your music, your way. 123",color=Muted,fontSize=15.sp)
                if(active!=null)GlassActionButton({showCurrentLicense=true},enabled=!busy){Text(uiText("View accepted license"))}
            }
            GlassTextField(query,{query=it.take(100)},Modifier.fillMaxWidth(),singleLine=true,
                placeholder={Text(uiText("Search Google Fonts"))},leadingIcon={Icon(SettingsIcons.Search,null,tint=Muted)})
            if(active!=null)GlassActionButton({run("Couldn't reset the font."){GoogleFontStore.reset(context)}},Modifier.fillMaxWidth(),enabled=!busy){Text(uiText("Use system default"))}
            error?.let{Text(it,color=Muted,fontSize=13.sp)}
            val names=remember(catalog,query){catalog?.names.orEmpty().filter{it.contains(query.trim(),ignoreCase=true)}}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(if(catalog==null)"Loading catalog…" else if(refreshing)"Refreshing catalog…" else "${names.size} of ${catalog!!.names.size} fonts",
                    Modifier.weight(1f),color=Muted,fontSize=12.sp)
                GlassActionButton({scope.launch{refresh(true)}},enabled=!busy && !refreshing){Text(uiText("Refresh"))}
            }
            refreshNotice?.let{Text(it,color=Muted,fontSize=12.sp)}
            LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false).heightIn(max=330.dp)) {
                items(names,key={it}){name->
                    Row(Modifier.fillMaxWidth().clickable(enabled=!busy && !refreshing && name!=active?.name){
                        run("Couldn't find compatible font files or a license. No font was downloaded."){
                            pending=GoogleFontStore.review(context,name,checkNotNull(catalog))
                        }
                    }.padding(vertical=14.dp,horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(name,Modifier.weight(1f),color=Ink,fontSize=16.sp,fontFamily=FontFamily.SansSerif)
                        Icon(if(name==active?.name)RecordIcons.Done else SettingsIcons.Chevron,
                            if(name==active?.name)"Selected" else null,tint=Muted,modifier=Modifier.size(20.dp))
                    }
                    HorizontalDivider(color=Ink.copy(alpha=.05f))
                }
            }
        }
    }
}
