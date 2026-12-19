package `in`.nishantapps.vesper.integration.mcp

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import `in`.nishantapps.vesper.VesperApplication
import `in`.nishantapps.vesper.MainActivity
import `in`.nishantapps.vesper.data.fonts.GoogleFontStore
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Night
import `in`.nishantapps.vesper.ui.theme.LocalAppFont
import `in`.nishantapps.vesper.ui.theme.appTypography
import `in`.nishantapps.vesper.ui.theme.artworkAccent

/** A transient, app-owned consent window over the task the user is using. */
class McpConsentActivity : ComponentActivity() {
    private val requestNumber = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNumber.value = intent.getStringExtra(REQUEST)
        if (Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        val connection = (application as VesperApplication).mcp
        setContent {
            val request = connection.consent
            if (request != null && request.number == requestNumber.value) {
                val font = GoogleFontStore.active.collectAsState().value?.family
                CompositionLocalProvider(LocalAppFont provides font) {
                    MaterialTheme(typography = appTypography(font),
                        colorScheme = darkColorScheme(background = Night, surface = Night, onSurface = Ink,
                            primary = artworkAccent(null))) {
                        McpConsent(connection, openVesper = {
                            connection.openMcpSettings()
                            startActivity(Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                            finishAndRemoveTask()
                        })
                    }
                }
            } else {
                LaunchedEffect(Unit) { finishAndRemoveTask() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestNumber.value = intent.getStringExtra(REQUEST)
    }

    internal companion object {
        const val REQUEST = "vesper.mcp.consent_request"
    }
}

