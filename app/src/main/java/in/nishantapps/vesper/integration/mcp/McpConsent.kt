package `in`.nishantapps.vesper.integration.mcp

import android.os.Build
import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Muted
import `in`.nishantapps.vesper.ui.components.Night
import `in`.nishantapps.vesper.ui.components.RecordIcons
import `in`.nishantapps.vesper.ui.components.glass
import `in`.nishantapps.vesper.ui.navigation.VesperWordmarkEmblem
import `in`.nishantapps.vesper.ui.theme.LocalAppFont
import vesper.mcp.Consent

@Composable
internal fun McpConsent(connect: McpConnect, openVesper: (() -> Unit)? = null) {
    val request = connect.consent ?: return
    val banner = openVesper != null
    key(request.number) {
        Dialog(
            onDismissRequest = { connect.decide(false) },
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
        ) {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect {
                window?.setGravity(if (banner) Gravity.TOP else Gravity.BOTTOM)
                window?.setDimAmount(if (banner) .14f else .30f)
                if (Build.VERSION.SDK_INT >= 31) window?.setHideOverlayWindows(true)
            }
            Box(
                modifier = Modifier.fillMaxWidth().padding(
                    horizontal = if (banner) 12.dp else 0.dp,
                    vertical = if (banner) 14.dp else 0.dp
                ),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Night.copy(alpha = if (banner) .90f else .82f),
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                ) {
                    val deny = { connect.decide(false); Unit }
                    val allow = { connect.decide(true); Unit }
                    if (openVesper != null) ConsentBanner(request, deny, allow, openVesper)
                    else ConsentSheet(request, deny, allow)
                }
            }
        }
    }
}

@Composable
private fun ConsentBanner(request: Consent, deny: () -> Unit, allow: () -> Unit, openVesper: () -> Unit) {
    Column(
        Modifier.glass(28, 1.05f).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                VesperWordmarkEmblem(Modifier.size(25.dp))
                Spacer(Modifier.width(6.dp))
                Text("Vesper MCP", Modifier.weight(1f), color = Ink, fontWeight = FontWeight.SemiBold)
                val green = Color(0xff86c9a6)
                Box(Modifier.size(6.dp).background(green, RoundedCornerShape(50)))
                Spacer(Modifier.width(5.dp))
                Text("Requesting access", color = green, fontSize = 11.sp)
            }
            ConsentTitle("Authorize connection")
            Text(
                "${clientLabel(request)} wants to connect to your Vesper MCP host.",
                color = Ink, fontSize = 14.sp
            )
            request.host?.let { Text(it, color = Ink, fontSize = 13.sp) }
            CallbackDestination(request)
            BrowserCode(request, Modifier.fillMaxWidth())
            Text(permissionLabels(request).joinToString(" · "), color = Muted, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GlassActionButton(onClick = deny) { Text("Deny") }
            Spacer(Modifier.width(6.dp))
            GlassActionButton(onClick = allow) { Text("Allow", fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = openVesper, contentPadding = PaddingValues(horizontal = 3.dp)) {
                Text("Open Vesper", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.width(4.dp))
                Icon(RecordIcons.Chevron, null, Modifier.size(13.dp), tint = Muted)
            }
        }
    }
}

@Composable
private fun ConsentSheet(request: Consent, deny: () -> Unit, allow: () -> Unit) {
    Column(
        Modifier.glass(28, 1.25f).padding(horizontal = 22.dp).padding(top = 10.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp)
            .background(Ink.copy(alpha = .28f), RoundedCornerShape(50)))
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                VesperWordmarkEmblem(Modifier.size(34.dp))
                Spacer(Modifier.width(5.dp))
                Text("vesper.", color = Ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            }
            ConsentTitle("Authorize client", Modifier.fillMaxWidth(), TextAlign.Center)
            Text("${clientLabel(request)} wants to connect to your Vesper MCP bridge.",
                modifier = Modifier.fillMaxWidth(),
                color = Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
            CallbackDestination(request, Modifier.fillMaxWidth(), TextAlign.Center)
            BrowserCode(request, Modifier.fillMaxWidth(), TextAlign.Center)
            permissionLabels(request).forEach { label ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(RecordIcons.Done, null, Modifier.size(18.dp), tint = Muted)
                    Text(label, color = Ink, fontSize = 14.sp)
                }
            }
        }
        GlassActionButton(onClick = allow, modifier = Modifier.fillMaxWidth()) {
            Text("Allow access", fontWeight = FontWeight.SemiBold)
        }
        TextButton(onClick = deny, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Deny", color = Muted, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ConsentTitle(title: String, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text(title, modifier.semantics { heading() }, color = Ink, fontSize = 22.sp, lineHeight = 27.sp,
        fontFamily = LocalAppFont.current, fontWeight = FontWeight.SemiBold, textAlign = align)
}

private fun clientLabel(request: Consent) = request.clientName ?: "An MCP client"

@Composable
private fun CallbackDestination(request: Consent, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text("Callback: ${request.callbackOrigin}", modifier, color = Muted, fontSize = 12.sp, textAlign = align)
}

@Composable
private fun BrowserCode(request: Consent, modifier: Modifier, align: TextAlign? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Match your browser code", Modifier.fillMaxWidth(), color = Muted, fontSize = 12.sp, textAlign = align)
        Text(request.number, Modifier.fillMaxWidth(), color = Ink, fontSize = 22.sp, letterSpacing = 1.2.sp,
            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, textAlign = align)
    }
}

private fun permissionLabels(request: Consent): List<String> = buildList {
    when {
        "playback.read" in request.scopes && "queue.read" in request.scopes -> add("View playback & upcoming tracks")
        "playback.read" in request.scopes -> add("View now playing")
        "queue.read" in request.scopes -> add("View upcoming tracks")
    }
    if ("library.read" in request.scopes) add("Search library & playlists")
    if ("playback.control" in request.scopes) add("Control playback")
    if ("playlist.write" in request.scopes) add("Create & edit playlists")
    if ("playlist.delete" in request.scopes) add("Delete playlists")
    if ("playlist.cover" in request.scopes) add("Change playlist covers")
}

