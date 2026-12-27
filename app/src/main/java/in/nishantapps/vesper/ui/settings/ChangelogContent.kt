package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.localization.uiText


import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.data.updates.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ReleaseTimeline(notes: List<ReleaseNotes>) {
    val accent = Accent
    val rail = Muted.copy(alpha = .32f)
    Column(Modifier.fillMaxWidth()) {
        notes.forEachIndexed { index, release ->
            key(release.tag) {
                var expanded by rememberSaveable { mutableStateOf(index == 0) }
                val reveal = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    reveal.animateTo(1f, tween(260, delayMillis = 40 * index.coerceAtMost(4)))
                }
                val rotation by animateFloatAsState(if (expanded) 90f else 0f, label = "Release chevron")
                Column(
                    Modifier.fillMaxWidth().graphicsLayer {
                        alpha = reveal.value
                        translationY = 6.dp.toPx() * (1f - reveal.value)
                    }.drawBehind {
                        val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr)
                            7.dp.toPx() else size.width - 7.dp.toPx()
                        val dot = Offset(x, 24.dp.toPx())
                        if (index > 0) drawLine(rail, Offset(x, 0f), dot, 1.dp.toPx())
                        if (index < notes.lastIndex) drawLine(rail, dot, Offset(x, size.height), 1.dp.toPx())
                        drawCircle(if (index == 0) accent else Muted, 4.dp.toPx(), dot)
                    }.padding(start = 24.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                            .semantics { heading(); stateDescription = if (expanded) appText(R.string.ui_expanded) else appText(R.string.ui_collapsed) }
                            .heightIn(min = 48.dp).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(release.tag, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                            release.date?.let { Text(it, color = Muted, fontSize = 12.sp) }
                        }
                        Icon(RecordIcons.Chevron, null, Modifier.size(18.dp).rotate(rotation), tint = Muted)
                    }
                    AnimatedVisibility(expanded, enter = expandVertically(), exit = shrinkVertically()) {
                        Column(Modifier.padding(top = 4.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            release.sections.forEach { section ->
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(section.title, color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    section.entries.forEach { entry ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Text(stringResource(R.string.ui_symbol_ee8d5537d), color = Muted, fontSize = 14.sp, lineHeight = 20.sp)
                                            Text(entry, Modifier.weight(1f), color = Ink, fontSize = 14.sp, lineHeight = 20.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChangelogContent(previousVersion:String?=null,automatic:Boolean=false,asPage:Boolean=false,onDone:()->Unit) {
    val context=LocalContext.current
    val history by produceState<List<ReleaseNotes>?>(null) { value=bundledReleaseHistory(context) }
    var all by remember(automatic) { mutableStateOf(!automatic && !BuildConfig.DEBUG) }
    val notes=history.orEmpty()
    val bundledPrevious=remember(notes) { previousNotes(notes,BuildConfig.VERSION_NAME) }
    val published by produceState<ReleaseNotes?>(null) {
        if(BuildConfig.DEBUG)value=previousPublishedRelease(BuildConfig.VERSION_NAME)
    }
    val previous=published ?: bundledPrevious
    val selected=when {
        all -> notes
        BuildConfig.DEBUG -> listOfNotNull(previous)
        else -> notesSince(notes,previousVersion,BuildConfig.VERSION_NAME).ifEmpty {
            notes.filter { it.tag=="v"+BuildConfig.VERSION_NAME }
        }
    }
    // Parent VesperSheet supplies a finite viewport; all body content scrolls
    // inside it. The Done action is outside the scrolling region.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().heightIn(max=maxHeight).padding(horizontal=if(asPage)0.dp else 16.dp).padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(!asPage)Headline(if(automatic)stringResource(R.string.ui_what_s_new) else stringResource(R.string.ui_changelog),26)
                Text(stringResource(R.string.ui_installed_v)+BuildConfig.VERSION_NAME,color=Muted,fontSize=12.sp)
                if(BuildConfig.DEBUG)Text(
                    if(published!=null)stringResource(R.string.ui_debug_preview_previous_published_release)+published!!.tag
                    else stringResource(R.string.ui_debug_preview_previous_bundled_release)+(previous?.let{" "+it.tag} ?: ""),
                    color=Accent,fontSize=12.sp)
                if(history==null)Text(stringResource(R.string.ui_loading_release_notes),color=Muted)
                else if(selected.isEmpty())Text(stringResource(R.string.ui_no_release_notes_available),color=Muted)
                else ReleaseTimeline(selected)
                if(!all && notes.isNotEmpty())GlassActionButton({all=true},Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_view_all_versions))}
                if(all && BuildConfig.DEBUG && previous!=null)GlassActionButton({all=false},Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_previous_release_preview))}
            }
            GlassActionButton(onDone,Modifier.fillMaxWidth()){Text(stringResource(R.string.ui_done))}
        }
    }
}
