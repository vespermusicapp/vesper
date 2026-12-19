package `in`.nishantapps.vesper.integration.mcp

import android.app.Application
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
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
        active = false
        status = reason
        service?.stopSelf()
    }

    fun decide(allow: Boolean) = server?.decide(allow)

    fun connect(input: String, key: String) {
        if (active) return
        val url = input.trim().toHttpUrlOrNull()
        if (url == null || !url.isHttps || url.encodedPath != "/" || url.query != null ||
            url.fragment != null || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            !key.matches(Regex("[a-f0-9]{64}"))) {
            status = "Enter an HTTPS origin and a 64-character lowercase hex key."
            return
        }
        val base = url.toString().removeSuffix("/")
        pending = base to Request.Builder().url("$base/device").header("Authorization", "Bearer $key").build()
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
                if (server === device) device.expire()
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

@Composable
internal fun McpSettings(connect: McpConnect) {
    var show by remember { mutableStateOf(false) }
    TextButton(onClick = { show = true }) {
        Text(if (connect.active) "Manage MCP connection" else "Connect a gateway")
    }
    if (!show) return
    var origin by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("MCP Connect · Experimental") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(connect.status)
                if (connect.active) {
                    Text("MCP stays active when you close Vesper. Disconnect here or in the notification to revoke access.")
                } else {
                    Text("MCP runs in the background until disconnected. Use a gateway you trust. It can see tokens and playback requests.")
                    OutlinedTextField(origin, { origin = it }, singleLine = true,
                        label = { Text("https://your-gateway") })
                    OutlinedTextField(key, { key = it.trim() }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), label = { Text("Pairing key") })
                }
            }
        },
        confirmButton = {
            if (connect.active) TextButton(onClick = { connect.disconnect() }) { Text("Disconnect & revoke") }
            else Button(onClick = { connect.connect(origin, key); key = "" }) { Text("Connect") }
        },
        dismissButton = { TextButton(onClick = { show = false }) { Text("Close") } }
    )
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
