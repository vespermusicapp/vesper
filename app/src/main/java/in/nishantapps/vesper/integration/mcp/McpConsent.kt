package `in`.nishantapps.vesper.integration.mcp

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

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
import androidx.compose.ui.graphics.Brush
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
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnClickOutside = false,
                decorFitsSystemWindows = banner
            )
        ) {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect {
                window?.setGravity(if (banner) Gravity.TOP else Gravity.BOTTOM)
                window?.setDimAmount(if (banner) .14f else .30f)
                if (!banner && Build.VERSION.SDK_INT >= 29) window?.isNavigationBarContrastEnforced = false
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
                    shape = if (banner) RoundedCornerShape(28.dp)
                        else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = Night.copy(alpha = .90f),
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                ) {
                    val deny = { connect.decide(false) }
                    val allow = { connect.decide(true) }
                    if (openVesper != null) ConsentBanner(request, deny, allow, openVesper)
                    else ConsentSheet(request, deny, allow)
                }
            }
        }
    }
}

@Composable
internal fun ConsentBanner(request: Consent, deny: () -> Unit, allow: () -> Unit, openVesper: () -> Unit) {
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
                Text(stringResource(R.string.ui_vesper_mcp), Modifier.weight(1f), color = Ink, fontWeight = FontWeight.SemiBold)
                val green = Color(0xff86c9a6)
                Box(Modifier.size(6.dp).background(green, RoundedCornerShape(50)))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.ui_requesting_access), color = green, fontSize = 11.sp)
            }
            ConsentTitle("Authorize connection")
            Text(
                stringResource(R.string.ui_value_wants_to_connect_to_your_vesper_mcp_host , (clientLabel(request)).toString()),
                color = Ink, fontSize = 14.sp
            )
            request.host?.let { Text(it, color = Ink, fontSize = 13.sp) }
            CallbackDestination(request)
            BrowserCode(request, Modifier.fillMaxWidth())
            Text(permissionLabels(request).joinToString(" · "), color = Muted, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GlassActionButton(onClick = deny) { Text(stringResource(R.string.ui_deny)) }
            Spacer(Modifier.width(6.dp))
            GlassActionButton(onClick = allow) { Text(stringResource(R.string.ui_allow), fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = openVesper, contentPadding = PaddingValues(horizontal = 3.dp)) {
                Text(stringResource(R.string.ui_open_vesper), color = Muted, fontSize = 12.sp)
                Spacer(Modifier.width(4.dp))
                Icon(RecordIcons.Chevron, null, Modifier.size(13.dp), tint = Muted)
            }
        }
    }
}

@Composable
private fun ConsentSheet(request: Consent, deny: () -> Unit, allow: () -> Unit) {
    Column(
        Modifier.background(Brush.verticalGradient(listOf(Ink.copy(alpha = .09f), Color.Transparent)))
            .navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).width(32.dp).height(3.dp)
                .background(Ink.copy(alpha = .28f), RoundedCornerShape(50))
        )
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VesperWordmarkEmblem(Modifier.size(24.dp))
                ConsentTitle(request.clientName?.let { "Allow $it?" } ?: "Allow MCP access?")
            }
            CallbackDestination(request)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.ui_match_browser_code), Modifier.weight(1f), color = Muted, fontSize = 12.sp)
                VerificationCode(request.number)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.ui_permissions), Modifier.semantics { heading() }, color = Muted,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                permissionLabels(request).forEach { label ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(RecordIcons.Done, null, Modifier.size(17.dp), tint = Muted)
                        Text(label, color = Ink, fontSize = 14.sp)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = deny, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.ui_deny), color = Muted)
            }
            GlassActionButton(onClick = allow, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.ui_allow), fontWeight = FontWeight.SemiBold)
            }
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
    Text(stringResource(R.string.ui_callback_value , (request.callbackOrigin).toString()), modifier, color = Muted, fontSize = 12.sp, textAlign = align)
}

@Composable
private fun BrowserCode(request: Consent, modifier: Modifier, align: TextAlign? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.ui_match_your_browser_code), Modifier.fillMaxWidth(), color = Muted, fontSize = 12.sp, textAlign = align)
        VerificationCode(request.number, Modifier.fillMaxWidth(), align)
    }
}

@Composable
private fun VerificationCode(number: String, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text(number, modifier, color = Ink, fontSize = 22.sp, letterSpacing = 1.2.sp,
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, textAlign = align)
}

private fun permissionLabels(request: Consent): List<String> = buildList {
    when {
        "playback.read" in request.scopes && "queue.read" in request.scopes -> add("See now playing & up next")
        "playback.read" in request.scopes -> add("See now playing")
        "queue.read" in request.scopes -> add("See upcoming tracks")
    }
    if ("library.read" in request.scopes) add("Search tracks & read playlists")
    if ("playback.control" in request.scopes) add("Play, skip, seek & edit the queue")
    if ("playlist.write" in request.scopes) add("Create & edit playlists")
    if ("playlist.delete" in request.scopes) add("Delete playlists")
    if ("playlist.cover" in request.scopes) add("Upload or remove covers")
}

