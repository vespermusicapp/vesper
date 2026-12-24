package `in`.nishantapps.vesper.ui.account

import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.ui.components.*

import android.net.Uri
import android.graphics.Bitmap
import java.net.URI
import java.util.Locale
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import `in`.nishantapps.vesper.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip

private val loginHosts = setOf(
    "accounts.google.com", "music.youtube.com", "www.youtube.com",
    "youtube.com", "m.youtube.com", "accounts.youtube.com",
    "consent.google.com", "consent.youtube.com", "myaccount.google.com",
    "gds.google.com", "google.com", "www.google.com",
    "accounts.google.co.in", "google.co.in", "www.google.co.in",
    "support.google.com", "policies.google.com"
)

// Complete Google's normal YouTube sign-in handoff before entering Music.
internal const val MUSIC_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F"

internal fun allowedLoginPage(address: String): Boolean {
    val uri = runCatching { URI(address) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) &&
        uri.host?.lowercase(Locale.ROOT) in loginHosts &&
        uri.rawUserInfo == null && uri.port in listOf(-1, 443)
}

internal fun allowedLoginNavigation(address: String): Boolean =
    address == "about:blank" || allowedLoginPage(address)

internal fun isMusicSessionPage(address: String): Boolean =
    allowedLoginPage(address) && runCatching { URI(address).host.equals("music.youtube.com", true) }.getOrDefault(false)

private const val MUSIC_SESSION_CONFIG_JS = """
(() => {
    if (location.origin !== 'https://music.youtube.com') return null;
    const get = key => window.ytcfg?.get?.(key) ?? window.yt?.config_?.[key];
    const index = get('SESSION_INDEX');
    return {
        authUser: index == null ? '' : String(index),
        visitorData: String(get('VISITOR_DATA') ?? ''),
        dataSyncId: String(get('DATASYNC_ID') ?? '')
    };
})()
"""

private fun visibleBlockedDestination(uri: Uri): String {
    // Report only scheme and hostname, never parameters, paths or login secrets.
    val scheme = uri.scheme.orEmpty().take(24)
    val host = uri.host.orEmpty().take(100)
    return if (host.isNotBlank()) "$scheme://$host" else scheme.ifBlank { "unknown address" }
}

@Composable
internal fun YouTubeLoginScreen(model: RoomModel,onClose: () -> Unit) {
    var host by remember { mutableStateOf("accounts.google.com") }
    var onMusicPage by remember { mutableStateOf(false) }
    var navigationError by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var capturingSession by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var rendererFailed by remember { mutableStateOf(false) }
    val busy=model.youtubeAccountBusy || capturingSession
    val musicHandoff=host in setOf("www.youtube.com","youtube.com","m.youtube.com")
    LaunchedEffect(model.youtubeAccountConnected) { if (model.youtubeAccountConnected) onClose() }

    // Dedicated native screen, not a resizable/draggable modal sheet.
    // Google owns all credentials, account selection and verification UI.
    Box(Modifier.fillMaxSize().background(Night)
        .pointerInput(Unit) { awaitPointerEventScope { while(true)awaitPointerEvent() } }
        .windowInsetsPadding(WindowInsets.safeDrawing)
        .semantics { paneTitle=appText(R.string.ui_connect_youtube_music) }) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max=720.dp).fillMaxWidth().fillMaxHeight(),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Image(painterResource(R.drawable.ic_vesper),null,Modifier.size(36.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ui_connect_youtube_music),color=Ink,fontSize=19.sp,fontWeight=FontWeight.SemiBold,
                        maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text("https://$host",color=Muted,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                IconButton(onClick=onClose,enabled=!busy) {
                    Icon(RecordIcons.Close,stringResource(R.string.ui_close_sign_in),tint=Ink)
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                if(progress<100)LinearProgressIndicator(progress={progress.coerceIn(0,100)/100f},
                    modifier=Modifier.fillMaxSize(),color=Accent)
            }
            if(!rendererFailed)AndroidView(
                factory = { context ->
                    ManagedWebView(context).apply {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        webChromeClient=object:WebChromeClient(){
                            override fun onProgressChanged(view:WebView,newProgress:Int){progress=newProgress}
                        }
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.setSupportMultipleWindows(false)
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        webViewClient = object : WebViewClient() {
                            override fun onRenderProcessGone(view:WebView,detail:android.webkit.RenderProcessGoneDetail):Boolean {
                                if(webView===view) {
                                    webView=null;onMusicPage=false;capturingSession=false;progress=100
                                    rendererFailed=true
                                    navigationError="Sign-in page stopped. Reload to try again."
                                }
                                (view as ManagedWebView).dispose(rendererExited=true)
                                ErrorReporter.report("account","login_renderer_exited")
                                return true
                            }
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                val allowed = allowedLoginNavigation(request.url.toString())
                                if (!allowed) {
                                    navigationError = "Blocked sign-in destination: " + visibleBlockedDestination(request.url)
                                }
                                return !allowed
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                onMusicPage = false
                                progress=0
                                val address = url.orEmpty()
                                val uri = Uri.parse(address)
                                if (address == "about:blank") return
                                if (!allowedLoginPage(address)) {
                                    view.stopLoading()
                                    navigationError = "Blocked sign-in destination: " + visibleBlockedDestination(uri)
                                } else {
                                    host = uri.host.orEmpty()
                                    navigationError = null
                                }
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                                if (request.isForMainFrame) {
                                    progress=100
                                    navigationError="Could not load the sign-in page."
                                    ErrorReporter.report("account", "login_page_error", code=error.errorCode)
                                }
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                                if (request.isForMainFrame) {
                                    progress=100
                                    navigationError="Sign-in page unavailable. Try reloading."
                                    ErrorReporter.report("account", "login_http_error", code=response.statusCode)
                                }
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                progress=100
                                val address = url.orEmpty()
                                val uri = Uri.parse(address)
                                if (allowedLoginPage(address)) {
                                    host = uri.host.orEmpty()
                                    onMusicPage = host == "music.youtube.com"
                                    if (onMusicPage) CookieManager.getInstance().flush()
                                } else {
                                    onMusicPage = false
                                }
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                val address = url.orEmpty()
                                if (allowedLoginPage(address)) {
                                    host = Uri.parse(address).host.orEmpty()
                                    onMusicPage = host == "music.youtube.com"
                                }
                            }
                        }
                        // Standard Android WebView user agent; no password interception,
                        // changed security checks or OAuth user-agent spoofing.
                        webView = this
                        loadUrl(MUSIC_LOGIN_URL)
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
                onReset = null,
                onRelease = { view -> if(webView===view)webView=null;view.dispose() }
            ) else Box(Modifier.fillMaxWidth().weight(1f))
            Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                (navigationError ?: model.youtubeAccountError)?.let {
                    Text(it,color=Accent,fontSize=12.sp)
                }
                if(onMusicPage) {
                    Text(stringResource(R.string.ui_connect_this_account),color=Ink,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
                    Text(stringResource(R.string.ui_use_this_device_only_youtube_music_session_in_vesper),color=Muted,fontSize=12.sp)
            GlassActionButton(
                onClick = {
                    val view = webView
                    if (view != null && onMusicPage && isMusicSessionPage(view.url.orEmpty())) {
                        capturingSession = true
                        // Read only the provider's page configuration after the explicit confirmation.
                        // No JS bridge, credential capture, or modification of provider checks.
                        view.evaluateJavascript(MUSIC_SESSION_CONFIG_JS) { raw ->
                            capturingSession = false
                            val candidate = if (webView === view && isMusicSessionPage(view.url.orEmpty()))
                                MusicPageSession.parse(raw) else null
                            if (candidate == null) model.reportYoutubeSessionMissing()
                            else model.verifyYoutubeAccount(candidate)
                        }
                    } else model.reportYoutubeSessionMissing()
                },
                enabled = onMusicPage && !busy,
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.ui_use_this_account))
            }

                } else if(musicHandoff) {
                    GlassActionButton(onClick={webView?.loadUrl(MUSIC_ORIGIN)},
                        enabled=!busy,modifier=Modifier.fillMaxWidth().height(48.dp)) {
                        Text(stringResource(R.string.ui_continue_to_youtube_music))
                        Icon(RecordIcons.Chevron,null,Modifier.size(20.dp))
                    }
                } else {
                    Text(stringResource(R.string.ui_sign_in_on_google_s_page_to_continue),color=Muted,fontSize=12.sp)
                }
                if(navigationError!=null || model.youtubeAccountError!=null) {
                    GlassActionButton(onClick={navigationError=null;if(rendererFailed){rendererFailed=false;progress=0}else webView?.reload()},enabled=!busy) {
                        Text(stringResource(R.string.ui_reload_page))
                    }
                }
            }
        }
    }
}
