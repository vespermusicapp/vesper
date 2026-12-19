package `in`.nishantapps.vesper.integration.mcp

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
import vesper.mcp.DeviceServer
import vesper.mcp.Request as TunnelRequest
import java.util.concurrent.TimeUnit

internal class McpConnect(private val app: Application) {
    private var pending: Pair<String, Request>? = null
    private var owner: McpService? = null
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
    var active by mutableStateOf(false)
        private set
    var authorized by mutableStateOf(emptyList<AuthorizedClient>())
        private set
    var consent by mutableStateOf<Consent?>(null)
        private set

    fun disconnect(reason: String = "Disconnected") {
        pending = null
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

    fun decide(allow: Boolean) = server?.decide(allow)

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
        val base = url.toString().removeSuffix("/")
        pending = base to Request.Builder().url("$base/device")
            .header("Authorization", "Bearer $key")
            .header("X-Vesper-Heartbeat", "1")
            .build()
        status = "Connecting…"
        active = true
        runCatching { app.startForegroundService(serviceIntent) }
            .onFailure { disconnect("Open Vesper and retry starting MCP.") }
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
            val redirects = saved.optJSONArray(id) ?: return@mapNotNull null
            id to (0 until redirects.length()).map { redirects.optString(it) }.toSet()
        }.toMap()
        val device = DeviceServer(base, {
            consent = it
            service.showStatus(if (it == null) status else "Open Vesper to review an access request")
        }, registrations = clients, saveRegistration = { id, redirects ->
            saved.put(id, JSONArray(redirects))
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

    private fun open(service: McpService, device: DeviceServer, request: Request, base: String) {
        val scope = service.scope
        status = "Connecting to $base…"
        service.showStatus(status)
        val connection = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch(Dispatchers.Main) {
                    if (webSocket !== socket) return@launch
                    if (text == "ping") return@launch
                    if (text == "ready") {
                        retryDelaySeconds = 1
                        status = "Connected to $base"
                        service.showStatus(status)
                        return@launch
                    }
                    runCatching {
                        require(text.length <= 262144)
                        val frame = JSONObject(text)
                        val reply = device.handle(TunnelRequest.decode(frame))
                        updateAuthorized()
                        if (!webSocket.send(reply.encode(frame.getString("id")))) {
                            lost(webSocket, "reply socket closed")
                        }
                    }.onFailure { lost(webSocket, "invalid relay frame") }
                }
            }
            private fun lost(ws: WebSocket, detail: String, rejected: Boolean = false) {
                scope.launch(Dispatchers.Main) {
                    if (socket !== ws) return@launch
                    Log.i("VesperMcp", "Tunnel closed: $detail")
                    if (rejected) {
                        disconnect("Pairing rejected. Check the key and gateway.")
                        return@launch
                    }
                    socket = null
                    ws.cancel()
                    val seconds = retryDelaySeconds
                    retryDelaySeconds = (seconds * 2).coerceAtMost(30)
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
            401 -> error("Client access expired or was revoked.")
            503 -> error("The host phone is offline.")
        }
        check(response.isSuccessful) { "The gateway could not complete the request." }
        val result = JSONObject(response.body?.string().orEmpty()).optJSONObject("result")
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
    val code = remember(entered) { AccessCode.parse(entered)?.takeIf { gatewayUrl(it.origin) != null } }
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (connect.active) {
            Text(connect.status)
            Button(onClick = {
                issued = connect.newClientCode()
                issueStatus = if (issued == null) "Client code unavailable." else ""
            }) { Text("Create Client code") }
            if (issueStatus.isNotEmpty()) Text(issueStatus)
            Text("Authorized clients", style = MaterialTheme.typography.titleMedium)
            if (connect.authorized.isEmpty()) Text("No active grants")
            connect.authorized.forEach { client ->
                val name = if (client.id.startsWith("Vesper client ")) {
                    "Vesper client " + client.id.removePrefix("Vesper client ").take(8)
                } else "OAuth client " + client.id.take(12)
                Text(name)
                Text(client.scopes.sorted().joinToString(", "))
                Text(client.lastUsed?.let { "Last used " + java.text.DateFormat.getDateTimeInstance()
                    .format(java.util.Date(it)) } ?: "Unused grant")
                TextButton(onClick = { connect.revokeClient(client.id) }) { Text("Revoke $name") }
                HorizontalDivider()
            }
            TextButton(onClick = { issued = null; connect.disconnect() }) { Text("Disconnect & revoke all") }
        } else if (viewer != null) {
            McpClientView(checkNotNull(viewer)) { viewer = null }
        } else {
            Text(connect.status)
            OutlinedTextField(entered, { entered = it.take(2048) }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                label = { Text("Access code") })
            if (code != null) Text("${code.role.label.replaceFirstChar { it.uppercase() }} access · ${code.origin}")
            if (entered.isNotBlank() && code == null) Text("Enter a valid Vesper Admin or Client code.")
            Button(enabled = code != null, onClick = {
                val access = code ?: return@Button
                entered = ""
                if (access.role == AccessCode.Role.ADMIN) connect.connect(access) else viewer = access
            }) { Text("Connect") }
        }
    }
    val clientCode = issued
    if (clientCode != null && connect.active) {
        AlertDialog(
            onDismissRequest = { issued = null },
            title = { Text("Client code") },
            text = { Text("Share this code with someone you trust. It gives read access to this phone’s current track and queue for one hour.") },
            confirmButton = {
                Button(onClick = {
                    val clip = ClipData.newPlainText("Vesper Client code", clientCode)
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                    issued = null
                }) { Text("Copy code") }
            },
            dismissButton = { TextButton(onClick = { issued = null }) { Text("Close") } }
        )
    }
}

@Composable
private fun McpClientView(code: AccessCode, disconnect: () -> Unit) {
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
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            playback = null
            queue = null
            status = if (failure is IllegalStateException) failure.message.orEmpty()
                else "Could not reach the host phone."
        }
    }
    Text("Client access · ${code.origin}")
    Text(status)
    playback?.let { Text("${it.optString("title")} · ${it.optString("artist")}") }
    queue?.let { tracks ->
        Text("Up next", style = MaterialTheme.typography.titleMedium)
        for (index in 0 until tracks.length()) {
            val track = tracks.getJSONObject(index)
            Text("${track.optString("title")} · ${track.optString("artist")}")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { refresh++ }) { Text("Refresh") }
        TextButton(onClick = disconnect) { Text("Disconnect") }
    }
}

@Composable
internal fun McpConsent(connect: McpConnect) {
    val request = connect.consent ?: return
    key(request.number) {
        AlertDialog(
            onDismissRequest = { connect.decide(false) },
            title = { Text("Allow ChatGPT access?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Only approve if your browser shows this code")
                    Text(request.number, style = MaterialTheme.typography.headlineMedium)
                    Text("Client ID · ${request.client}")
                    if ("playback.read" in request.scopes) Text("Read the current track, playback state, position and duration")
                    if ("queue.read" in request.scopes) Text("Read the next 20 titles and artists in your queue")
                    if ("playback.control" in request.scopes) Text("Resume, pause and skip tracks")
                    Text("Expires in one hour. Disconnect in Settings to revoke sooner.")
                }
            },
            confirmButton = { Button(onClick = { connect.decide(true) }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { connect.decide(false) }) { Text("Deny") } }
        )
    }
}
