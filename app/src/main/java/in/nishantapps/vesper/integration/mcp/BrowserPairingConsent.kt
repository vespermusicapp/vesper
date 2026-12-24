package `in`.nishantapps.vesper.integration.mcp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Muted
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import `in`.nishantapps.vesper.R

@Composable
internal fun BrowserPairingConsent(connect: McpConnect) {
    val request = connect.browserPairing ?: return
    if (connect.consent != null) return // Never stack over an OAuth client authorization.
    AlertDialog(
        onDismissRequest = { if (!connect.browserPairingBusy) connect.dismissBrowserPairing() },
        title = { Text(stringResource(R.string.ui_mcp_browser_pairing_title)) },
        text = {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect {
                if (android.os.Build.VERSION.SDK_INT >= 31) window?.setHideOverlayWindows(true)
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(PAIRING_HOST)
                Text(pairingCode(request), fontFamily = FontFamily.Monospace, fontSize = 26.sp)
                Text(stringResource(R.string.ui_mcp_browser_pairing_description))
                connect.browserPairingError?.let { Text(stringResource(it)) }
                if (connect.browserPairingError == R.string.ui_mcp_browser_pairing_setup)
                    TextButton(onClick = connect::configureBrowserPairing) {
                        Text(stringResource(R.string.ui_mcp_browser_pairing_settings))
                    }
            }
        },
        confirmButton = {
            TextButton(onClick = connect::approveBrowserPairing, enabled = !connect.browserPairingBusy) {
                Text(stringResource(if (connect.browserPairingBusy) R.string.ui_connecting else R.string.ui_allow))
            }
        },
        dismissButton = {
            TextButton(onClick = connect::dismissBrowserPairing, enabled = !connect.browserPairingBusy) {
                Text(stringResource(R.string.ui_deny))
            }
        }
    )
}

@Composable
internal fun BrowserPairingBanner(connect: McpConnect, challenge: String,
    allow: () -> Unit, deny: () -> Unit, openVesper: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ui_vesper_mcp), color = Muted, fontSize = 12.sp)
            Text(stringResource(R.string.ui_mcp_browser_pairing_title), color = Ink,
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(PAIRING_HOST, color = Muted, fontSize = 13.sp)
            Text(pairingCode(challenge), color = Ink, fontFamily = FontFamily.Monospace, fontSize = 26.sp)
            Text(stringResource(R.string.ui_mcp_browser_pairing_description), color = Muted, fontSize = 13.sp)
            connect.browserPairingError?.let { Text(stringResource(it), color = Ink, fontSize = 13.sp) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassActionButton(onClick = deny, enabled = !connect.browserPairingBusy) { Text(stringResource(R.string.ui_deny)) }
            GlassActionButton(onClick = allow, enabled = !connect.browserPairingBusy) {
                Text(stringResource(if (connect.browserPairingBusy) R.string.ui_connecting else R.string.ui_allow))
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = openVesper) { Text(stringResource(R.string.ui_open_vesper), color = Muted, fontSize = 12.sp) }
        }
    }
}
