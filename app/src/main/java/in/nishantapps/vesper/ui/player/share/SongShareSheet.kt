package `in`.nishantapps.vesper.ui.player.share

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.isRemoteTrack
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.adaptive.adaptiveFocusOutline
import `in`.nishantapps.vesper.ui.localization.uiText

internal fun songShareLink(song:Record,position:Long,atTime:Boolean):String? {
    val id=song.tracks.singleOrNull()?.takeIf{it.isRemoteTrack}?.id?.removePrefix("yt-track-") ?: return null
    if(!id.matches(Regex("[A-Za-z0-9_-]{11}")))return null
    return "https://music.youtube.com/watch?v=$id"+if(atTime && position>=1000)"&t=${position/1000}s" else ""
}

internal data class ClipShareTarget(val component:ComponentName?,val story:Boolean=false,
    val packageName:String?=component?.packageName)
private fun ShareOption.component():ComponentName?=activityName?.let{ComponentName(packageName,it)}
private fun discoverShareDestinations(context:Context,hasLink:Boolean):List<ShareRoute> {
    val pm=context.packageManager
    fun targets(action:String,mime:String,kind:ShareKind):List<ShareRoute> {
        val probe=Intent(action).setType(mime)
        if(kind==ShareKind.INSTAGRAM_STORY)probe.setPackage("com.instagram.android")
        return pm.queryIntentActivities(probe,PackageManager.MATCH_DEFAULT_ONLY).mapNotNull { result ->
            val info=result.activityInfo ?: return@mapNotNull null
            if(!info.exported || !info.enabled || !info.applicationInfo.enabled || info.packageName==context.packageName ||
                (!info.permission.isNullOrEmpty() && context.checkSelfPermission(info.permission)!=PackageManager.PERMISSION_GRANTED))return@mapNotNull null
            val appLabel=info.applicationInfo.loadLabel(pm).toString().ifBlank{info.packageName}
            val activityLabel=result.loadLabel(pm).toString().ifBlank{appLabel}
            ShareRoute(info.packageName,info.name,appLabel,activityLabel,kind)
        }
    }
    val links=if(hasLink)targets(Intent.ACTION_SEND,"text/plain",ShareKind.LINK) else emptyList()
    val videos=targets(Intent.ACTION_SEND,"video/mp4",ShareKind.VIDEO)
    val stories=targets("com.instagram.share.ADD_TO_STORY","video/mp4",ShareKind.INSTAGRAM_STORY)
    return links+videos+stories
}

@Composable
internal fun SongShareSheet(song:Record,position:Long,onDismiss:()->Unit,onClip:(ClipShareTarget?)->Unit) {
    val context=LocalContext.current
    val pm=context.packageManager
    var atTime by remember(song.id){mutableStateOf(false)}
    val link=songShareLink(song,position,atTime)
    val hasLink=link!=null
    var destinations by remember(song.id,hasLink) { mutableStateOf<List<ShareRoute>>(emptyList()) }
    var generation by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var selectedPackage by remember(song.id){mutableStateOf<String?>(null)}
    LaunchedEffect(context,song.id,hasLink,generation) {
        loading=true
        try {
            destinations=withContext(Dispatchers.IO){discoverShareDestinations(context,hasLink)}
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){destinations=emptyList()}
        finally{loading=false}
    }
    // Refresh on package changes while this sheet is open. No broad package visibility permission.
    DisposableEffect(context,song.id,hasLink) {
        val receiver=object:android.content.BroadcastReceiver() {
            override fun onReceive(ctx:Context?,intent:Intent?) {
                generation++
            }
        }
        val filter=android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED);addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED);addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        androidx.core.content.ContextCompat.registerReceiver(context,receiver,filter,
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    fun send(component:ComponentName?=null,packageName:String?=null) {
        val value=link ?: return
        val intent=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,value)
        try {
            val target=when {
                component!=null->intent.setComponent(component)
                packageName!=null->Intent.createChooser(intent.setPackage(packageName),appText(R.string.ui_share_song))
                else->Intent.createChooser(intent,appText(R.string.ui_share_song))
            }
            context.startActivity(target)
            onDismiss()
        } catch(_:Exception) { Toast.makeText(context,appText(R.string.ui_sharing_app_unavailable),Toast.LENGTH_SHORT).show() }
    }
    val quick=destinations.firstOrNull { it.kind==ShareKind.LINK &&
        (it.activityLabel.equals("Quick Share",true)||it.activityLabel.equals("Nearby Share",true)) }
    val apps=remember(destinations,quick){groupShareRoutes(destinations.filter{it!=quick})}
    val selected=apps.firstOrNull{it.packageName==selectedPackage}
    LaunchedEffect(apps,loading) {
        if(!loading && selectedPackage!=null && selected==null)selectedPackage=null
    }
    BackHandler(selected!=null){selectedPackage=null}
    fun openOption(option:ShareOption) {
        if(option.kind==ShareKind.LINK)send(option.component(),option.packageName)
        else onClip(ClipShareTarget(option.component(),option.kind==ShareKind.INSTAGRAM_STORY,option.packageName))
    }
    // VesperSheet supplies the actual frosted material; do not cover it with
    // another opaque panel. Keep the header fixed and the destinations scrollable.
    Column(Modifier.fillMaxWidth().padding(bottom=20.dp)) {
        Row(Modifier.fillMaxWidth().padding(start=24.dp,end=24.dp,top=8.dp,bottom=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Cover(song,Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)),description=null)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.ui_share),fontSize=24.sp,fontWeight=FontWeight.SemiBold,color=Ink)
                Text(song.title,color=Muted,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())) {
        if(link!=null && position>=1000) {
            Row(Modifier.fillMaxWidth().padding(start=24.dp,end=18.dp,top=2.dp,bottom=12.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Icon(RecordIcons.History,null,Modifier.size(21.dp),tint=Muted)
                Text(stringResource(R.string.ui_start_at)+" "+ stringResource(R.string.ui_d_02d).format(position/60000,position/1000%60),
                    Modifier.weight(1f),color=if(atTime)Accent else Muted,fontSize=13.sp)
                LiquidGlassSwitch(atTime,{atTime=it},Modifier.semantics{contentDescription=appText(R.string.ui_share_at_current_playback_time)})
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=12.dp),
            horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            for(app in apps) {
                key(app.packageName) {
                    val image=remember(app.packageName,generation) { runCatching {
                        val icon=pm.getApplicationIcon(app.packageName)
                        Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888).also {
                            icon.setBounds(0,0,128,128);icon.draw(Canvas(it))
                        }.asImageBitmap()
                    }.getOrNull() }
                    ShareDestinationTile(app.label,selected=selectedPackage==app.packageName,onClick={
                        selectedPackage=if(selectedPackage==app.packageName)null else app.packageName
                    }) {
                        if(image!=null)Image(image,null,Modifier.size(52.dp).clip(CircleShape))
                        else Icon(SongMenuIcons.Share,null,Modifier.size(30.dp),tint=Ink)
                    }
                }
            }
            ShareDestinationTile(stringResource(R.string.ui_music_clip),onClick={onClip(null)}) {
                Icon(SongMenuIcons.MusicClip,null,Modifier.size(32.dp),tint=Ink)
            }
        }
        if(loading)LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal=24.dp),color=Accent)
        AnimatedVisibility(selected!=null,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()) {
            val displayed=selected ?: return@AnimatedVisibility
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider(Modifier.padding(horizontal=24.dp,vertical=8.dp),color=Ink.copy(alpha=.075f))
                Row(Modifier.fillMaxWidth().padding(start=26.dp,end=16.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(uiText(displayed.label),Modifier.weight(1f),fontSize=17.sp,color=Ink,fontWeight=FontWeight.SemiBold)
                    IconButton(onClick={selectedPackage=null}){Icon(SongMenuIcons.Close,stringResource(R.string.ui_close_app_options),tint=Muted)}
                }
                displayed.options.forEach { option ->
                    val icon=when(option.kind){
                        ShareKind.LINK->SongMenuIcons.Link
                        ShareKind.VIDEO->SongMenuIcons.MusicClip
                        ShareKind.INSTAGRAM_STORY->RecordIcons.Image
                    }
                    // The activity label is provided by the receiving app. Include the
                    // payload type where the same activity accepts both link and video.
                    val label=if(option.generic)option.label else option.label+
                        if(option.kind==ShareKind.LINK)" · Link" else " · Clip"
                    ShareRow(label,icon,subtitle=if(option.generic)stringResource(R.string.ui_choose_destination_in_value , (displayed.label).toString()) else null) {
                        openOption(option)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal=24.dp,vertical=12.dp),color=Ink.copy(alpha=.075f))
        if(link!=null) {
            ShareRow(stringResource(R.string.ui_copy_link),SongMenuIcons.Link) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(appText(R.string.ui_song_link),link))
                Toast.makeText(context,appText(R.string.ui_link_copied),Toast.LENGTH_SHORT).show();onDismiss()
            }
            if(quick!=null)ShareRow(stringResource(R.string.ui_quick_share),SongMenuIcons.QuickShare){send(ComponentName(quick.packageName,quick.activityName))}
            ShareRow(stringResource(R.string.ui_share_with_other_apps),SongMenuIcons.ShareExternal){send()}
        }
        ShareRow(stringResource(R.string.ui_create_music_clip),SongMenuIcons.MusicClip){onClip(null)}
        }
    }
}

@Composable
private fun ShareDestinationTile(label:String,selected:Boolean=false,onClick:()->Unit,content:@Composable ()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,spring(dampingRatio=.8f,stiffness=450f),label="share destination press")
    Column(Modifier.width(82.dp).heightIn(min=100.dp).adaptiveFocusOutline(16).clip(RoundedCornerShape(16.dp))
        .background(Ink.copy(alpha=if(selected).10f else .07f*amount))
        .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=onClick)
        .padding(horizontal=3.dp,vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(52.dp).graphicsLayer{scaleX=1f-.10f*amount;scaleY=scaleX},
            contentAlignment=Alignment.Center){content()}
        Text(label,color=Muted,fontSize=12.sp,lineHeight=16.sp,textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@Composable private fun ShareRow(label:String,icon:ImageVector,subtitle:String?=null,action:()->Unit) {
    val interaction=remember{MutableInteractionSource()}
    val pressed by interaction.collectIsPressedAsState()
    val amount by animateFloatAsState(if(pressed)1f else 0f,spring(dampingRatio=.85f,stiffness=450f),label="share action press")
    Row(Modifier.fillMaxWidth().padding(horizontal=24.dp).heightIn(min=62.dp)
        .adaptiveFocusOutline(12).clip(RoundedCornerShape(12.dp))
        .background(Ink.copy(alpha=.065f*amount))
        .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=action)
        .padding(horizontal=2.dp,vertical=16.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(30.dp),contentAlignment=Alignment.Center) {
            Icon(icon,null,Modifier.size(26.dp).graphicsLayer{scaleX=1f-.075f*amount;scaleY=scaleX},tint=Ink)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(uiText(label),color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
            if(subtitle!=null)Text(subtitle,color=Muted,fontSize=12.sp)
        }
    }
}
