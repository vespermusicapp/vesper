package `in`.nishantapps.vesper.integration.mcp

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.provider.Settings
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.net.Network
import android.os.SystemClock
import android.util.Log
import `in`.nishantapps.vesper.data.session.SessionStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import `in`.nishantapps.vesper.ui.components.Accent
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.GlassTextField
import `in`.nishantapps.vesper.ui.components.Ink
import `in`.nishantapps.vesper.ui.components.Muted
import `in`.nishantapps.vesper.ui.components.Night
import `in`.nishantapps.vesper.ui.components.RecordIcons
import `in`.nishantapps.vesper.ui.components.SongMenuIcons
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import `in`.nishantapps.vesper.ui.theme.LocalAppFont
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import vesper.mcp.AccessCode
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
    var openSettingsRequested by mutableStateOf(false)
        private set

    fun openMcpSettings() { openSettingsRequested = true }

    fun consumeOpenMcpSettings() {
        openSettingsRequested = false
    }

    internal var libraryTools: McpLibraryTools? = null
    private val accessStore by lazy { SessionStore(app, SessionStore.Slot.MCP) }
    private val accessStoreMutex = Mutex()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var accessToRemember: AccessCode? = null
    var savedAccess by mutableStateOf<AccessCode?>(null)
        private set
    var accessStorageError by mutableStateOf(false)
        private set

    fun loadSavedAccess() {
        appScope.launch {
            accessStoreMutex.withLock {
                savedAccess = withContext(Dispatchers.IO) {
                    accessStore.load()?.takeIf { it.expires > System.currentTimeMillis() }
                        ?.let { AccessCode.parse(it.token) }
                        ?.takeIf { gatewayUrl(it.origin) != null }
                }
            }
        }
    }

    fun rememberAccess(code: AccessCode) {
        appScope.launch {
            accessStoreMutex.withLock {
                if (savedAccess == code) return@withLock
                val written = withContext(Dispatchers.IO) {
                    val encoded = AccessCode.encode(code.role, code.origin, code.credential)
                    accessStore.save(encoded, Long.MAX_VALUE)
                }
                accessStorageError = !written
                if (written) savedAccess = code
            }
        }
    }

    fun forgetAccess(code: AccessCode? = null) {
        appScope.launch {
            accessStoreMutex.withLock {
                if (code != null && code != savedAccess) return@withLock
                withContext(Dispatchers.IO) { accessStore.clear() }
                savedAccess = null
                accessStorageError = false
            }
        }
    }

    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        owner?.showConsentNotification(!visible && consent != null)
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
    val connected: Boolean get() = active && status.startsWith("Connected to ")
    var active by mutableStateOf(false)
        private set
    var authorized by mutableStateOf(emptyList<AuthorizedClient>())
        private set
    var consent by mutableStateOf<Consent?>(null)
        private set

    fun disconnect(reason: String = "Disconnected") {
        if (active) Log.i("VesperMcp", "host_stopped attempt=$attemptNumber")
        pending = null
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
        server?.revoke()
        server = null
        authorized = emptyList()
        active = false
        status = reason
        service?.stopSelf()
    }

    fun decide(allow: Boolean) {
        if (consent != null) Log.i("VesperMcp", "oauth_consent approved=$allow")
        server?.decide(allow)
    }

    fun newClientCode(): String? = server?.clientCode()?.also { updateAuthorized() }

    fun revokeClient(id: String) {
        server?.revokeClient(id)
        updateAuthorized()
    }

    private fun updateAuthorized() {
        authorized = server?.authorizedClients().orEmpty()
    }

    fun connect(code: AccessCode) {
        if (active || code.role != AccessCode.Role.ADMIN) return
        val url = gatewayUrl(code.origin) ?: return
        val key = code.credential
        accessToRemember = code
        val base = url.toString().removeSuffix("/")
        pending = base to Request.Builder().url("$base/device")
            .header("Authorization", "Bearer $key")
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
        val device = DeviceServer(base, {
            consent = it
            service.showStatus(if (it == null) status else "Open Vesper to review an access request")
            service.offerConsent(it, uiVisible)
        }, registrations = clients, saveRegistration = { id, registration ->
            saved.put(id, JSONObject().put("redirects", JSONArray(registration.redirects))
                .put("name", registration.name))
            registrations.edit().putString(base, saved.toString()).apply()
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
        status = "Connecting to $base…"
        service.showStatus(status)
        val connection = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch(Dispatchers.Main) {
                    if (webSocket !== socket) return@launch
                    if (text == "ping") return@launch
                    if (text == "ready") {
                        accessToRemember?.let(::rememberAccess)
                        accessToRemember = null
                        retryDelaySeconds = 1
                        val elapsed = SystemClock.elapsedRealtime() - startedAt
                        Log.i("VesperMcp", "tunnel_ready attempt=$attempt elapsedMs=$elapsed")
                        status = "Connected to $base"
                        service.showStatus(status)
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
                    Log.w("VesperMcp", "tunnel_lost attempt=$attempt detail=$detail rejected=$rejected")
                    if (rejected) {
                        savedAccess?.takeIf { it.role == AccessCode.Role.ADMIN && it.origin == base &&
                            "Bearer ${it.credential}" == request.header("Authorization")
                        }?.let { forgetAccess(it) }
                        disconnect("Pairing rejected. Check the key and gateway.")
                        return@launch
                    }
                    socket = null
                    ws.cancel()
                    val seconds = retryDelaySeconds
                    retryDelaySeconds = (seconds * 2).coerceAtMost(30)
                    Log.i("VesperMcp", "tunnel_retry attempt=$attempt delaySeconds=$seconds")
                    status = "Reconnecting in ${seconds}s…"
                    service.showStatus(status)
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
        })
        socket = connection
    }
}

private fun gatewayUrl(value: String): HttpUrl? = value.toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.encodedPath == "/" && it.query == null && it.fragment == null &&
        it.username.isEmpty() && it.password.isEmpty() && value == it.toString().removeSuffix("/")
}

private val mcpClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS).build()
}

private class ClientAccessRejected : Exception()

private suspend fun readTool(code: AccessCode, name: String): JSONObject = withContext(Dispatchers.IO) {
    check(code.role == AccessCode.Role.CLIENT)
    val url = checkNotNull(gatewayUrl(code.origin)).newBuilder().addPathSegment("mcp").build()
    val body = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
        .put("params", JSONObject().put("name", name))
    val request = Request.Builder().url(url)
        .header("Authorization", "Bearer ${code.credential}")
        .header("Accept", "application/json, text/event-stream")
        .post(body.toString().toRequestBody("application/json".toMediaType())).build()
    mcpClient.newCall(request).execute().use { response ->
        when (response.code) {
            401 -> throw ClientAccessRejected()
            503 -> error("The host phone is offline.")
        }
        check(response.isSuccessful) { "The gateway could not complete the request." }
        val result = JSONObject(response.body.string()).optJSONObject("result")
        check(result != null && !result.optBoolean("isError")) { "Playback information is unavailable." }
        JSONObject(result.getJSONArray("content").getJSONObject(0).getString("text"))
    }
}

@Composable
internal fun McpSettings(connect: McpConnect) {
    val context = LocalContext.current
    var entered by remember { mutableStateOf("") }
    var viewer by remember { mutableStateOf<AccessCode?>(null) }
    var issued by remember { mutableStateOf<String?>(null) }
    var issueStatus by remember { mutableStateOf("") }
    var replacing by remember { mutableStateOf(false) }
    val code = remember(entered) { AccessCode.parse(entered)?.takeIf { gatewayUrl(it.origin) != null } }
    val saved = connect.savedAccess
    LaunchedEffect(connect) { connect.loadSavedAccess() }
    fun open(access: AccessCode) {
        entered = ""
        replacing = false
        if (access.role == AccessCode.Role.ADMIN) connect.connect(access) else viewer = access
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            connect.active -> {
                var more by remember { mutableStateOf(false) }
                if (!connect.connected) Text(connect.status, color = Muted, fontSize = 13.sp)
                if (connect.authorized.isEmpty()) Text("No authorized clients yet", color = Muted)
                connect.authorized.forEach { client ->
                    val name = client.displayName ?: if (client.id.startsWith("Vesper client ")) {
                        "Vesper client " + client.id.removePrefix("Vesper client ").take(8)
                    } else "OAuth client " + client.id.take(8)
                    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(name, color = Ink, fontSize = 18.sp, lineHeight = 22.sp,
                                fontFamily = LocalAppFont.current, fontWeight = FontWeight.SemiBold)
                            Text("${clientScopeLabel(client.scopes)}  ·  ${clientConnectedSince(client.expires)}",
                                color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                        TextButton(onClick = { connect.revokeClient(client.id) }) {
                            Text("Revoke", color = McpDisconnectTint)
                        }
                    }
                }
                Box(Modifier.align(Alignment.End)) {
                    IconButton(onClick = { more = true }) {
                        Icon(RecordIcons.More, "MCP settings", tint = Muted)
                    }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text("Create Client code") }, onClick = {
                            more = false
                            issued = connect.newClientCode()
                            issueStatus = if (issued == null) "Client code unavailable." else ""
                        })
                        DropdownMenuItem(text = {
                            Text(if (Settings.canDrawOverlays(context)) "Popover settings" else "Allow consent popovers")
                        }, onClick = {
                            more = false
                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + context.packageName)))
                        })
                        DropdownMenuItem(text = { Text("Notification settings") }, onClick = {
                            more = false
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        })
                    }
                }
                if (issueStatus.isNotEmpty()) Text(issueStatus, color = Muted)
            }
            viewer != null -> {
                val access = checkNotNull(viewer)
                McpPanel("Client connection") {
                    McpClientView(access, verified = { connect.rememberAccess(access) },
                        rejected = { connect.forgetAccess(access) }, disconnect = { viewer = null })
                }
            }
            saved != null && !replacing -> McpPanel("Saved connection") {
                McpIconLabel(SongMenuIcons.Link, saved.origin)
                Text(if (saved.role == AccessCode.Role.ADMIN) "Admin access" else "Read-only Client access",
                    color = Muted, fontSize = 13.sp)
                if (connect.status != "Disconnected") Text(connect.status, color = Muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { open(saved) }, modifier = Modifier.weight(1f)) {
                        Icon(RecordIcons.Sync, null, Modifier.size(18.dp), tint = Accent)
                        Spacer(Modifier.width(8.dp))
                        Text("Reconnect", color = Accent)
                    }
                    IconButton(onClick = { replacing = true }) {
                        Icon(RecordIcons.Add, "Use another code", tint = Ink)
                    }
                    IconButton(onClick = { connect.forgetAccess() }) {
                        Icon(RecordIcons.Close, "Forget saved code", tint = Muted)
                    }
                }
            }
            else -> McpPanel("Connect to MCP") {
                Text("Paste an Admin or Client code.", color = Muted, fontSize = 13.sp)
                if (connect.status != "Disconnected") Text(connect.status, color = Muted)
                GlassTextField(entered, { entered = it.take(2048) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                    label = { Text("Access code") }, placeholder = { Text("Paste your Vesper code") },
                    isError = entered.isNotBlank() && code == null)
                if (code != null) Text(code.origin, color = Ink, fontSize = 13.sp)
                if (entered.isNotBlank() && code == null) Text("Enter a valid Vesper access code.",
                    color = Muted, fontSize = 12.sp)
                GlassActionButton(enabled = code != null, onClick = { code?.let(::open) },
                    modifier = Modifier.fillMaxWidth()) { Text("Connect", color = Accent) }
                if (saved != null) {
                    TextButton(onClick = { replacing = false; entered = "" }) {
                        McpIconLabel(RecordIcons.Back, "Use saved connection")
                    }
                }
            }
        }
        if (connect.accessStorageError) Text("The code could not be saved on this phone.", color = Muted)
    }
    val clientCode = issued
    if (clientCode != null && connect.active) {
        Dialog(onDismissRequest = { issued = null }) {
            Surface(shape = RoundedCornerShape(26.dp), color = Night) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Client code", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text("This code gives read-only access to the current track and queue for one hour.",
                        color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                    GlassActionButton(onClick = {
                        val clip = ClipData.newPlainText("Vesper Client code", clientCode)
                        clip.description.extras = PersistableBundle().apply {
                            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                        }
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                        issued = null
                    }, modifier = Modifier.fillMaxWidth()) { Text("Copy code", color = Accent) }
                    GlassActionButton(onClick = { issued = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Close")
                    }
                }
            }
        }
    }
}

private val McpDisconnectTint = Color(0xffefaba9)

@Composable
internal fun McpDisconnectAction(connect: McpConnect) {
    var confirm by remember { mutableStateOf(false) }
    IconButton(onClick = { confirm = true }) {
        Icon(SongMenuIcons.Link, "Disconnect MCP and revoke all access",
            Modifier.size(23.dp), tint = McpDisconnectTint)
    }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false },
            title = { Text("Disconnect MCP?") },
            text = { Text("This revokes access for all connected clients.") },
            confirmButton = {
                TextButton(onClick = { confirm = false; connect.disconnect() }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
    }
}

private fun clientScopeLabel(scopes: Set<String>): String = when {
    scopes.any { it.startsWith("playlist.") } -> "Playlist management"
    "playback.control" in scopes && "queue.read" in scopes -> "Playback & queue"
    "playback.control" in scopes -> "Playback control"
    else -> "Read-only"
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
    return if (minutes == 0L) "Connected just now" else "Connected ${minutes}m ago"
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

@Composable
private fun McpIconLabel(icon: ImageVector, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = Muted)
        Text(label, color = Ink)
    }
}

@Composable
private fun McpClientView(code: AccessCode, verified: () -> Unit, rejected: () -> Unit,
                          disconnect: () -> Unit) {
    var refresh by remember(code) { mutableIntStateOf(0) }
    var playback by remember(code) { mutableStateOf<JSONObject?>(null) }
    var queue by remember(code) { mutableStateOf<JSONArray?>(null) }
    var status by remember(code) { mutableStateOf("Connecting…") }
    LaunchedEffect(code, refresh) {
        status = "Loading…"
        try {
            playback = readTool(code, "now_playing")
            queue = readTool(code, "up_next").optJSONArray("tracks")
            status = "Connected"
            Log.i("VesperMcp", "client_connected")
            verified()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("VesperMcp", "client_request_failed error=${failure.javaClass.simpleName}")
            playback = null
            queue = null
            status = when (failure) {
                is ClientAccessRejected -> {
                    rejected()
                    "Client access expired or was revoked."
                }
                is IllegalStateException -> failure.message.orEmpty()
                else -> "Could not reach the host phone."
            }
        }
    }
    Text(code.origin, color = Ink)
    Text(status, color = Muted, fontSize = 13.sp)
    playback?.let { Text("${it.optString("title")} · ${it.optString("artist")}", color = Ink) }
    queue?.let { tracks ->
        Text("Up next", color = Ink, fontWeight = FontWeight.SemiBold)
        for (index in 0 until tracks.length()) {
            val track = tracks.getJSONObject(index)
            Text("${track.optString("title")} · ${track.optString("artist")}", color = Muted)
        }
    }
    Row {
        TextButton(onClick = { refresh++ }) { McpIconLabel(RecordIcons.Sync, "Refresh") }
        TextButton(onClick = disconnect) { McpIconLabel(RecordIcons.Close, "Disconnect") }
    }
}
