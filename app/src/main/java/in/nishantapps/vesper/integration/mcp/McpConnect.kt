package `in`.nishantapps.vesper.integration.mcp

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import vesper.mcp.Consent
import vesper.mcp.DeviceServer
import vesper.mcp.Request as TunnelRequest
import java.util.concurrent.TimeUnit

internal class McpConnect(private val scope: CoroutineScope, private val execute: (String) -> String) {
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
        val old = socket
        socket = null
        old?.cancel()
        server?.revoke()
        server = null
        active = false
        status = reason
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
        val device = DeviceServer(base, { consent = it }, execute = execute)
        val request = Request.Builder().url("$base/device").header("Authorization", "Bearer $key").build()
        status = "Connecting…"
        active = true
        server = device
        val connection = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch(Dispatchers.Main) {
                    if (webSocket !== socket) return@launch
                    if (text == "ready") {
                        status = "Connected to $base"
                        return@launch
                    }
                    runCatching {
                        require(text.length <= 262144)
                        val frame = JSONObject(text)
                        val reply = device.handle(TunnelRequest.decode(frame))
                        check(webSocket.send(reply.encode(frame.getString("id"))))
                    }.onFailure { disconnect("Invalid gateway response") }
                }
            }
            private fun lost(ws: WebSocket) {
                scope.launch(Dispatchers.Main) {
                    if (socket === ws) disconnect("Connection lost. Check the gateway and key.")
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(webSocket)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = lost(webSocket)
        })
        socket = connection
        scope.launch {
            while (socket === connection) {
                delay(1000)
                if (socket === connection) device.expire()
            }
        }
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
                    Text("Disconnect to revoke all access. Android may suspend the connection in the background.")
                } else {
                    Text("Use a gateway you trust. It can see tokens and playback requests.")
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
