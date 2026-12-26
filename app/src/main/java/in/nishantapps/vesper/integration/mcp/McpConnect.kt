package `in`.nishantapps.vesper.integration.mcp


import `in`.nishantapps.vesper.ui.localization.appText

import androidx.compose.ui.res.stringResource

import `in`.nishantapps.vesper.R

import android.Manifest
import android.app.Application
import android.provider.Settings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.net.Network
import android.os.Build
import android.os.SystemClock
import android.util.Log
import `in`.nishantapps.vesper.data.session.SessionStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.compose.ui.text.font.FontWeight
import `in`.nishantapps.vesper.ui.components.Accent
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Muted
import `in`.nishantapps.vesper.ui.components.Night
import `in`.nishantapps.vesper.ui.components.RecordIcons
import `in`.nishantapps.vesper.ui.components.SongMenuIcons
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import `in`.nishantapps.vesper.ui.theme.LocalAppFont
import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import vesper.mcp.AuthorizedClient
import vesper.mcp.Consent
import vesper.mcp.ClientRegistration
import vesper.mcp.DeviceServer
import vesper.mcp.Request as TunnelRequest
import vesper.mcp.Reply
import vesper.mcp.endpoints
import vesper.mcp.rpcOperation
import java.util.concurrent.TimeUnit

internal class McpConnect(private val app: Application) {
    private var pending: Pair<String, Request>? = null
    private var owner: McpService? = null
    private var uiVisible = false
    private val approvalPresenter by lazy { McpApprovalPresenter(app, this) }

    internal fun backgroundTarget(): ApprovalTarget? =
        backgroundApprovalTarget(uiVisible, consent?.number, browserPairing)

    private fun refreshApprovalPresentation() { approvalPresenter.refresh() }
    private val pairingApi by lazy { PairingApi(app) }
    private val loopback by lazy { PairingLoopback { challenge -> appScope.launch { requestBrowserPairing(challenge) } } }
    private var pairingValidationInProgress = false
    private var lastPairingRequestAt = -10_000L
    private var pairingExpiry: Job? = null
    private var activeGateway: String? = null
    private var activeCredential: String? = null
    private var tunnelReady by mutableStateOf(false)
    var browserPairing by mutableStateOf<String?>(null)
        private set
    var browserPairingBusy by mutableStateOf(false)
        private set
    var browserPairingError by mutableStateOf<Int?>(null)
        private set

    fun handleBrowserPairingLink(uri: Uri?) {
        pairingChallenge(uri)?.let(::requestBrowserPairing)
    }

    private fun requestBrowserPairing(challenge: String) {
        if (!setupReady()) {
            if (uiVisible || !setupCompleted) openMcpSettings()
            return
        }
        if (!pairingToken.matches(challenge) || browserPairing != null || pairingValidationInProgress) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastPairingRequestAt < 3_000) return
        lastPairingRequestAt = now
        pairingValidationInProgress = true
        appScope.launch {
            try {
                val valid = withContext(Dispatchers.IO) { runCatching { pairingApi.validate(challenge) }.getOrDefault(false) }
                if (!valid || browserPairing != null) return@launch
                browserPairingError = null
                browserPairing = challenge
                refreshApprovalPresentation()
                pairingExpiry?.cancel()
                pairingExpiry = appScope.launch {
                    delay(120_000)
                    if (browserPairing == challenge) dismissBrowserPairing()
                }
            } finally {
                pairingValidationInProgress = false
            }
        }
    }

    fun dismissBrowserPairing() {
        pairingExpiry?.cancel()
        pairingExpiry = null
        browserPairing = null
        browserPairingError = null
        browserPairingBusy = false
        refreshApprovalPresentation()
    }

    fun configureBrowserPairing() {
        dismissBrowserPairing()
        openMcpSettings()
    }

    fun approveBrowserPairing() {
        if (!uiVisible) return
        approvePairing()
    }

    internal fun approveBrowserPairingFromOverlay(challenge: String) {
        if (!approvalPresenter.visibleFor(ApprovalTarget(ApprovalKind.BROWSER, challenge))) return
        approvePairing()
    }

    private fun approvePairing() {
        val challenge = browserPairing ?: return
        if (browserPairingBusy) return
        if (!setupReady()) {
            browserPairingError = R.string.ui_mcp_browser_pairing_setup
            return
        }
        browserPairingBusy = true
        browserPairingError = null
        appScope.launch {
            try {
                // The request was approved in a visible Vesper activity or permitted overlay.
                // It never bypasses OAuth client consent.
                val credential = withContext(Dispatchers.IO) {
                    runCatching { pairingApi.enroll(challenge) }.getOrNull()
                }
                if (browserPairing != challenge) return@launch
                if (credential == null) {
                    browserPairingError = R.string.ui_mcp_browser_pairing_failed
                    return@launch
                }
                if (active && activeCredential != credential) disconnect()
                if (!active) connect(credential)
                val ready = withTimeoutOrNull(25_000) {
                    snapshotFlow { tunnelReady }.first { it }
                    true
                } ?: false
                if (browserPairing != challenge || !ready || activeGateway != PAIRING_ORIGIN) {
                    if (browserPairing == challenge) browserPairingError = R.string.ui_mcp_browser_pairing_failed
                    return@launch
                }
                val completed = withContext(Dispatchers.IO) {
                    runCatching { pairingApi.complete(challenge, credential) }.getOrDefault(false)
                }
                if (browserPairing == challenge) {
                    if (completed) dismissBrowserPairing()
                    else browserPairingError = R.string.ui_mcp_browser_pairing_failed
                }
            } finally {
                if (browserPairing == challenge) browserPairingBusy = false
            }
        }
    }
    var openSettingsRequested by mutableStateOf(false)
        private set

    fun openMcpSettings() { openSettingsRequested = true }

    fun consumeOpenMcpSettings() {
        openSettingsRequested = false
    }

    internal var libraryTools: McpLibraryTools? = null
    private val accessStore by lazy { SessionStore(app, SessionStore.Slot.MCP) }
    private val accessStoreMutex = Mutex()
    private val settings by lazy { app.getSharedPreferences("mcp_preferences", Application.MODE_PRIVATE) }
    private var startupChecked = false
    var deviceAuthenticationBusy by mutableStateOf(false)
        private set
    private var deviceAuthenticationJob: Job? = null
    var setupCompleted by mutableStateOf(settings.getBoolean("mcp_setup_v2", false))
        private set

    private fun setupReady() = setupCompleted && Settings.canDrawOverlays(app) && mcpNotificationsEnabled(app)

    fun finishConsentSetup(): Boolean {
        if (!Settings.canDrawOverlays(app) || !mcpNotificationsEnabled(app)) return false
        setupCompleted = true
        settings.edit().putBoolean("mcp_setup_v2", true).apply()
        startLoopback()
        return true
    }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var accessToRemember: String? = null
    private var savedCredential by mutableStateOf<String?>(null)
    val hasSavedConnection: Boolean get() = savedCredential != null
    var accessStorageError by mutableStateOf(false)
        private set

    suspend fun loadSavedAccess() {
        accessStoreMutex.withLock {
            savedCredential = withContext(Dispatchers.IO) {
                val saved = accessStore.load()
                // Migrate away from legacy Admin/Client codes. Never retain an admin secret.
                val credential = saved?.takeIf { it.expires > System.currentTimeMillis() }
                    ?.token?.takeIf(deviceCredentialPattern::matches)
                if (saved != null && credential == null) accessStore.clear()
                credential
            }
        }
    }

    suspend fun reconnectOnStartup() {
        if (startupChecked || active || !setupReady()) return
        loadSavedAccess()
        if (startupChecked || !uiVisible || !setupReady()) return
        startupChecked = true
        if (settings.getBoolean("reconnect_on_startup", true)) authenticateDevice()
    }

    private fun rememberAccess(credential: String) {
        appScope.launch {
            accessStoreMutex.withLock {
                if (savedCredential == credential) return@withLock
                val written = withContext(Dispatchers.IO) { accessStore.save(credential, Long.MAX_VALUE) }
                accessStorageError = !written
                if (written) savedCredential = credential
            }
        }
    }

    private fun forgetAccess(credential: String? = null) {
        appScope.launch {
            accessStoreMutex.withLock {
                if (credential != null && credential != savedCredential) return@withLock
                withContext(Dispatchers.IO) { accessStore.clear() }
                savedCredential = null
                accessStorageError = false
            }
        }
    }

    fun reconnectSaved() { authenticateDevice() }

    fun authenticateDevice() {
        if (active || deviceAuthenticationBusy || !setupReady()) return
        deviceAuthenticationBusy = true
        deviceAuthenticationJob = appScope.launch {
            try {
                val credential = withContext(Dispatchers.IO) {
                    runCatching { pairingApi.authenticateDevice() }.getOrNull()
                }
                if (!active && setupReady()) {
                    // Retain compatibility with existing authorized gateway sessions.
                    (credential ?: savedCredential)?.let(::connect)
                }
            } finally {
                deviceAuthenticationBusy = false
            }
        }
    }

    private fun startLoopback() {
        if (!setupReady()) return
        appScope.launch(Dispatchers.IO) {
            runCatching { loopback.start() }.onFailure {
                Log.w("VesperMcp", "pairing_loopback_unavailable error=${it.javaClass.simpleName}")
            }
        }
    }

    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        if (visible) startLoopback()
        refreshApprovalPresentation()
    }
    private var attemptNumber = 0L
    private var retryDelaySeconds = 1
    private var retryJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val connectivity get() = app.getSystemService(ConnectivityManager::class.java)
    private val serviceIntent get() = Intent(app, McpService::class.java)

    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .pingInterval(20, TimeUnit.SECONDS).build()
    }
    private var socket: WebSocket? = null
    private var server: DeviceServer? = null
    var status by mutableStateOf("Disconnected")
        private set
    val connected: Boolean get() = active && tunnelReady
    var active by mutableStateOf(false)
        private set
    var authorized by mutableStateOf(emptyList<AuthorizedClient>())
        private set
    var consent by mutableStateOf<Consent?>(null)
        private set

    fun disconnectByUser() {
        settings.edit().putBoolean("reconnect_on_startup", false).apply()
        deviceAuthenticationJob?.cancel()
        disconnect()
    }

    fun disconnect(reason: String = "Disconnected") {
        if (active) Log.i("VesperMcp", "host_stopped attempt=$attemptNumber")
        pending = null
        activeGateway = null
        activeCredential = null
        tunnelReady = false
        accessToRemember = null
        val service = owner
        owner = null
        retryJob?.cancel()
        retryJob = null
        networkCallback?.let { callback ->
            runCatching { connectivity?.unregisterNetworkCallback(callback) }
        }
        networkCallback = null
        val old = socket
        socket = null
        old?.cancel()
        server?.closeConnection()
        server = null
        consent = null
        refreshApprovalPresentation()
        authorized = emptyList()
        active = false
        status = reason
        service?.stopSelf()
    }

    fun decide(allow: Boolean) {
        if (consent != null) Log.i("VesperMcp", "oauth_consent approved=$allow")
        server?.decide(allow)
    }

    fun revokeClient(id: String) {
        server?.revokeClient(id)
        updateAuthorized()
    }

    private fun updateAuthorized() {
        authorized = server?.authorizedClients().orEmpty()
    }

    private fun connect(credential: String) {
        if (active || !setupReady() || !deviceCredentialPattern.matches(credential)) return
        startupChecked = true
        accessToRemember = credential
        val base = PAIRING_ORIGIN
        activeGateway = base
        activeCredential = credential
        tunnelReady = false
        pending = base to Request.Builder().url("$base/device")
            .header("Authorization", "Bearer $credential")
            .header("X-Vesper-Heartbeat", "1")
            .build()
        status = "Connecting…"
        active = true
        runCatching { app.startForegroundService(serviceIntent) }
            .onFailure {
                Log.w("VesperMcp", "service_launch_failed error=${it.javaClass.simpleName}")
                disconnect("Open Vesper and retry starting MCP.")
            }
    }

    fun start(service: McpService) {
        val (base, request) = pending ?: return
        pending = null
        owner = service
        retryDelaySeconds = 1
        val registrations = app.getSharedPreferences("mcp_registrations", Application.MODE_PRIVATE)
        val saved = runCatching { JSONObject(registrations.getString(base, "{}").orEmpty()) }
            .getOrElse { JSONObject() }
        val clients = saved.keys().asSequence().mapNotNull { id ->
            val info = saved.optJSONObject(id)
            val redirects = (info?.optJSONArray("redirects") ?: saved.optJSONArray(id)) ?: return@mapNotNull null
            id to ClientRegistration((0 until redirects.length()).map { redirects.optString(it) }.toSet(),
                info?.opt("name") as? String)
        }.toMap()
        val sessionStore = SessionStore(app, SessionStore.Slot.MCP_CLIENTS)
        val device = DeviceServer(base, {
            consent = it
            refreshApprovalPresentation()
        }, registrations = clients, saveRegistration = { id, registration ->
            saved.put(id, JSONObject().put("redirects", JSONArray(registration.redirects))
                .put("name", registration.name))
            registrations.edit().putString(base, saved.toString()).apply()
        }, savedSessions = sessionStore.load()?.token, saveSessions = { data ->
            check(sessionStore.save(data, Long.MAX_VALUE)) { "Could not persist MCP authorization" }
        }, execute = service::execute)
        server = device
        open(service, device, request, base)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                service.scope.launch {
                    if (server !== device || retryJob == null || socket != null) return@launch
                    retryJob?.cancel()
                    retryJob = null
                    retryDelaySeconds = 1
                    open(service, device, request, base)
                }
            }
        }
        runCatching { connectivity?.registerDefaultNetworkCallback(callback) }
            .onSuccess { networkCallback = callback }
            .onFailure { Log.w("VesperMcp", "network_monitor_failed error=${it.javaClass.simpleName}") }
        service.scope.launch {
            while (server === device) {
                delay(1000)
                if (server === device) {
                    device.expire()
                    updateAuthorized()
                }
            }
        }
    }

    fun stopped(service: McpService) {
        if (owner === service) {
            owner = null
            disconnect()
        }
    }

    private fun logRequest(id: String, request: TunnelRequest, reply: Reply, startedAt: Long) {
        val route = request.path.takeIf { it in endpoints } ?: "other"
        val operation = if (route == "/mcp") rpcOperation(request.body) else route
        val response = if (route == "/mcp") runCatching { JSONObject(reply.body) }.getOrNull() else null
        val rpcError = response?.optJSONObject("error")?.optInt("code")
        val elapsedMs = SystemClock.elapsedRealtime() - startedAt
        val line = "request id=$id operation=$operation status=${reply.status} elapsedMs=$elapsedMs" +
            " auth=${request.auth.isNotBlank()} rpcError=$rpcError diagnostic=${reply.diagnostic ?: "none"}"
        if (reply.status >= 400 && reply.status != 401 || rpcError != null || reply.diagnostic != null) {
            Log.w("VesperMcp", line)
        } else Log.i("VesperMcp", line)
    }

    private fun open(service: McpService, device: DeviceServer, request: Request, base: String) {
        val scope = service.scope
        val attempt = ++attemptNumber
        val startedAt = SystemClock.elapsedRealtime()
        Log.i("VesperMcp", "tunnel_connecting attempt=$attempt")
        status = appText(R.string.ui_connecting_to_value, base)
        val connection = client.newWebSocket(request, object : WebSocketListener() {
            private var readyDeadline:Job?=null
            override fun onOpen(webSocket:WebSocket,response:Response) {
                scope.launch(Dispatchers.Main) {
                    if(socket!==webSocket)return@launch
                    Log.i("VesperMcp", "tunnel_upgrade attempt=$attempt status=${response.code} elapsedMs=${SystemClock.elapsedRealtime()-startedAt}")
                    // Distinguish HTTP/WebSocket establishment from gateway admission.
                    // Never treat timeout as authorization rejection or erase credentials.
                    readyDeadline?.cancel()
                    readyDeadline=scope.launch {
                        delay(12_000L)
                        if(socket===webSocket && !tunnelReady)lost(webSocket,"ready_timeout")
                    }
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch(Dispatchers.Main) {
                    if (webSocket !== socket) return@launch
                    if (text == "ping") return@launch
                    if (text == "ready") {
                        readyDeadline?.cancel()
                        readyDeadline=null
                        accessToRemember?.let {
                            settings.edit().putBoolean("reconnect_on_startup", true).apply()
                            rememberAccess(it)
                        }
                        accessToRemember = null
                        retryDelaySeconds = 1
                        val elapsed = SystemClock.elapsedRealtime() - startedAt
                        Log.i("VesperMcp", "tunnel_ready attempt=$attempt elapsedMs=$elapsed")
                        tunnelReady = true
                        status = appText(R.string.ui_connected_to_value, base)
                        return@launch
                    }
                    runCatching {
                        require(text.length <= 262144)
                        val frame = JSONObject(text)
                        val id = frame.getString("id")
                        val logId = id.takeIf { it.length == 36 && it.all { ch -> ch in "0123456789abcdef-" } } ?: "unknown"
                        val incoming = TunnelRequest.decode(frame)
                        val requestStartedAt = SystemClock.elapsedRealtime()
                        val reply = withTimeoutOrNull(8_500) { device.handle(incoming) }
                            ?: Reply(503, """{"error":"operation_timed_out"}""", diagnostic = "operation_timeout")
                        if (webSocket !== socket) return@launch
                        logRequest(logId, incoming, reply, requestStartedAt)
                        updateAuthorized()
                        if (!webSocket.send(reply.encode(id))) {
                            lost(webSocket, "reply socket closed")
                        }
                    }.onFailure {
                        if (it is CancellationException) throw it
                        lost(webSocket, "invalid_frame:${it.javaClass.simpleName}")
                    }
                }
            }
            private fun lost(ws: WebSocket, detail: String, rejected: Boolean = false) {
                scope.launch(Dispatchers.Main) {
                    if (socket !== ws) return@launch
                    readyDeadline?.cancel()
                    readyDeadline=null
                    Log.w("VesperMcp", "tunnel_lost attempt=$attempt detail=$detail rejected=$rejected ready=$tunnelReady elapsedMs=${SystemClock.elapsedRealtime()-startedAt}")
                    if (rejected) {
                        savedCredential?.takeIf { "Bearer $it" == request.header("Authorization") }
                            ?.let { forgetAccess(it) }
                        disconnect(appText(R.string.ui_mcp_pair_again))
                        return@launch
                    }
                    socket = null
                    tunnelReady = false
                    ws.cancel()
                    val seconds = retryDelaySeconds
                    retryDelaySeconds = (seconds * 2).coerceAtMost(30)
                    Log.i("VesperMcp", "tunnel_retry attempt=$attempt delaySeconds=$seconds")
                    status = appText(R.string.ui_reconnecting_in_values, seconds)
                    retryJob = scope.launch {
                        delay(seconds * 1000L)
                        retryJob = null
                        if (server === device && socket == null) open(service, device, request, base)
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                lost(webSocket, response?.let { "HTTP ${it.code}" } ?: t.javaClass.simpleName,
                    rejected = response?.code in listOf(401, 403))
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                lost(webSocket, "WebSocket close $code", rejected = code == 1008 && reason == "Unauthorized")
            }
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String) {
                lost(webSocket,"WebSocket closed $code",rejected=code==1008 && reason=="Unauthorized")
            }
        })
        socket = connection
    }
}

@Composable
internal fun McpSettings(connect: McpConnect) {
    val context = LocalContext.current
    var permissionRevision by remember { mutableIntStateOf(0) }
    val permissions = rememberMcpPermissions(permissionRevision)
    var showPermissionSettings by remember { mutableStateOf(false) }
    var browserUnavailable by remember { mutableStateOf(false) }
    LaunchedEffect(connect) { connect.loadSavedAccess() }
    fun openBrowser() {
        browserUnavailable = !runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$PAIRING_ORIGIN/connect")))
        }.isSuccess
    }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (!connect.setupCompleted) {
            McpPanel(stringResource(R.string.ui_mcp_setup_title)) {
                Text(stringResource(R.string.ui_mcp_setup_description), color = Muted, fontSize = 14.sp)
                GlassActionButton(onClick = { showPermissionSettings = true },
                    modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ui_mcp_start_setup), color = Accent)
                }
            }
        } else {
            // The permission checklist belongs in setup, not on the client list.
            // Pairing/permission actions are only shown when action is needed.
            McpPanel(stringResource(R.string.ui_mcp_authorized_clients)) {
                if (connect.authorized.isEmpty()) {
                    Text(stringResource(R.string.ui_no_authorized_clients_yet), color = Muted)
                }
                connect.authorized.forEach { client ->
                    val name = client.displayName ?: if (client.id.startsWith("Vesper client ")) {
                        "Vesper client " + client.id.removePrefix("Vesper client ").take(8)
                    } else "OAuth client " + client.id.take(8)
                    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(name, color = Ink, fontSize = 18.sp, lineHeight = 22.sp,
                                fontFamily = LocalAppFont.current, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.ui_value_value, clientScopeLabel(client.scopes),
                                clientConnectedSince(client.expires)),
                                color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                        TextButton(onClick = { connect.revokeClient(client.id) }) {
                            Text(stringResource(R.string.ui_revoke), color = McpDisconnectTint)
                        }
                    }
                }
                if (!permissions.ready) {
                    TextButton(onClick = { showPermissionSettings = true }) {
                        Text(stringResource(R.string.ui_mcp_fix_permissions), color = Accent)
                    }
                } else if (!connect.active) {
                    // Keep the administrator's existing secure recovery/pairing path
                    // accessible, without a separate connection/status section.
                    TextButton(onClick = connect::reconnectSaved, enabled = !connect.deviceAuthenticationBusy) {
                        Text(stringResource(R.string.ui_reconnect), color = Accent)
                    }
                    TextButton(onClick = ::openBrowser) {
                        Text(stringResource(R.string.ui_mcp_open_browser), color = Accent)
                    }
                    if (browserUnavailable) Text(stringResource(R.string.ui_mcp_browser_unavailable), color = Muted)
                }
            }
        }
        if (connect.accessStorageError) Text(stringResource(R.string.ui_mcp_device_save_failed), color = Muted)
    }
    if (showPermissionSettings) {
        McpPermissionSetup(firstSetup = !connect.setupCompleted,
            onDismiss = { showPermissionSettings = false },
            onContinue = { if (connect.finishConsentSetup()) { permissionRevision++; showPermissionSettings = false } })
    }
}

internal data class McpPermissions(val overlay: Boolean, val notifications: Boolean) {
    val ready: Boolean get() = overlay && notifications
}

private fun mcpNotificationsEnabled(context: Context): Boolean {
    val manager = context.getSystemService(android.app.NotificationManager::class.java)
    return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        manager?.getNotificationChannel("mcp_access_requests")?.importance != android.app.NotificationManager.IMPORTANCE_NONE
}

private fun readMcpPermissions(context: Context) =
    McpPermissions(Settings.canDrawOverlays(context), mcpNotificationsEnabled(context))

@Composable
private fun rememberMcpPermissions(refreshKey: Int = 0): McpPermissions {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var permissions by remember(context, refreshKey) { mutableStateOf(readMcpPermissions(context)) }
    DisposableEffect(lifecycle, context, refreshKey) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) permissions = readMcpPermissions(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return permissions
}

@Composable
private fun McpPermissionStatus(permissions: McpPermissions) {
    Text(stringResource(if (permissions.overlay) R.string.ui_mcp_overlay_enabled else R.string.ui_mcp_overlay_disabled),
        color = if (permissions.overlay) Accent else Muted, fontSize = 13.sp)
    Text(stringResource(if (permissions.notifications) R.string.ui_mcp_notification_enabled else R.string.ui_mcp_notification_disabled),
        color = if (permissions.notifications) Accent else Muted, fontSize = 13.sp)
}

@Composable
private fun McpPermissionSetup(firstSetup: Boolean, onDismiss: () -> Unit, onContinue: () -> Unit) {
    val context = LocalContext.current
    val latest = rememberMcpPermissions()
    var permissions by remember { mutableStateOf(readMcpPermissions(context)) }
    LaunchedEffect(latest) { permissions = readMcpPermissions(context) }
    var requestedNotifications by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissions = readMcpPermissions(context)
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permissions = readMcpPermissions(context)
    }
    fun requestNotifications() {
        if (!permissions.notifications && !requestedNotifications && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestedNotifications = true
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val channel = context.getSystemService(android.app.NotificationManager::class.java)
                ?.getNotificationChannel("mcp_access_requests")
            val intent = if (channel?.importance == android.app.NotificationManager.IMPORTANCE_NONE)
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, "mcp_access_requests")
            else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            settingsLauncher.launch(intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_mcp_permissions)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.ui_mcp_setup_permissions_description))
                McpPermissionStatus(permissions)
                if (!permissions.notifications) GlassActionButton(onClick = ::requestNotifications,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (requestedNotifications) R.string.ui_notification_settings
                        else R.string.ui_allow_notifications))
                }
                if (!permissions.overlay) GlassActionButton(onClick = {
                    settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + context.packageName)))
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.ui_allow_consent_popovers))
                }
                if (permissions.ready) Text(stringResource(R.string.ui_mcp_permissions_ready), color = Accent)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                permissions = readMcpPermissions(context)
                if (permissions.ready) onContinue()
            }, enabled = permissions.ready) {
                Text(stringResource(if (firstSetup) R.string.ui_mcp_finish_setup else R.string.ui_done))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) }
        }
    )
}

private val McpDisconnectTint = Color(0xffefaba9)

@Composable
internal fun McpDisconnectAction(connect: McpConnect) {
    var confirm by remember { mutableStateOf(false) }
    IconButton(onClick = { confirm = true }) {
        Icon(SongMenuIcons.Link, stringResource(R.string.ui_disconnect_mcp_and_revoke_all_access),
            Modifier.size(23.dp), tint = McpDisconnectTint)
    }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.ui_disconnect_mcp)) },
            text = { Text(stringResource(R.string.ui_this_revokes_access_for_all_connected_clients)) },
            confirmButton = {
                TextButton(onClick = { confirm = false; connect.disconnectByUser() }) { Text(stringResource(R.string.ui_disconnect)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.ui_cancel)) } })
    }
}

private fun clientScopeLabel(scopes: Set<String>): String = when {
    scopes.any { it.startsWith("playlist.") } -> appText(R.string.ui_playlist_management)
    "playback.control" in scopes && "queue.read" in scopes -> appText(R.string.ui_playback_queue)
    "playback.control" in scopes -> appText(R.string.ui_playback_control)
    else -> appText(R.string.ui_read_only)
}

@Composable
private fun clientConnectedSince(expires: Long): String {
    var now by remember(expires) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expires) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    val minutes = ((now - (expires - 3_600_000L)) / 60_000L).coerceAtLeast(0)
    return if (minutes == 0L) stringResource(R.string.ui_connected_just_now) else stringResource(R.string.ui_connected_valuem_ago, minutes)
}

@Composable
private fun McpPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Ink, fontFamily = LocalAppFont.current, fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold)
        content()
    }
}
