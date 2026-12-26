package vesper.mcp

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

private val random = SecureRandom()
private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
private fun secret() = encode(ByteArray(32).also(random::nextBytes))
private fun form(raw: String): Map<String, String> {
    fun decode(s: String) = URLDecoder.decode(s, "UTF-8")
    if (raw.isEmpty()) return emptyMap()
    return buildMap {
        for (field in raw.split('&')) {
            require('=' in field)
            require(put(decode(field.substringBefore('=')), decode(field.substringAfter('='))) == null)
        }
    }
}

data class Consent(val number: String, val client: String, val scopes: Set<String>,
                   val callbackOrigin: String, val clientName: String? = null, val host: String? = null)
data class ClientRegistration(val redirects: Set<String>, val name: String? = null)

private fun displayName(value: String?): String? = value?.take(160)
    ?.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
    ?.trim()?.take(80)?.ifBlank { null }
private data class Grant(
    val client: String, val redirect: String, val challenge: String, val scopes: Set<String>
)
private data class Pending(val ticket: String, val grant: Grant, val encodedState: String?, val expires: Long,
                           var approved: Boolean? = null)
data class AuthorizedClient(val id: String, val scopes: Set<String>, val lastUsed: Long?,
                            val expires: Long, val displayName: String? = null)
private data class Timed(val grant: Grant, val expires: Long, var lastUsed: Long? = null)

// Confined to the Android main thread. One server instance per connection.
class DeviceServer(
    private val base: String,
    private val prompt: (Consent?) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    registrations: Map<String, ClientRegistration> = emptyMap(),
    private val saveRegistration: (String, ClientRegistration) -> Unit = { _, _ -> },
    private val savedSessions: String? = null,
    private val saveSessions: (String) -> Unit = {},
    private val execute: suspend (String, JSONObject) -> String
) {
    private val chatGptOrigin = "https://chatgpt.com"
    private val callback = "$chatGptOrigin/connector_platform_oauth_redirect"
    private val resource = "$base/mcp"
    private val scopes = availableScopes
    private val connectorCallback = Regex("https://chatgpt\\.com/connector/oauth/[A-Za-z0-9_-]{1,128}")

    private fun isChatGptCallback(uri: String) = uri == callback || connectorCallback.matches(uri)

    private fun supportedCallback(value: String): Boolean {
        if (value.length !in 1..2048 || value.any { it !in '!'..'~' }) return false
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.rawFragment != null || uri.rawUserInfo != null) return false
        if (uri.port != -1 && uri.port !in 1..65535) return false
        val loopback = host in setOf("localhost", "127.0.0.1", "[::1]")
        if (uri.scheme != "https" && !(uri.scheme == "http" && loopback)) return false
        val reserved = setOf("code", "state", "iss", "error", "error_description", "error_uri")
        return uri.rawQuery.orEmpty().split('&', ';').none {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") in reserved
        }
    }
    private fun matchesRegisteredCallback(redirect: String, registration: ClientRegistration): Boolean {
        if (redirect in registration.redirects) return true
        if (!supportedCallback(redirect)) return false
        // Native clients may select a new port on a literal loopback interface.
        val candidate = URI(redirect)
        if (candidate.scheme != "http" || candidate.host !in setOf("127.0.0.1", "[::1]")) return false
        return registration.redirects.any { value ->
            val registered = URI(value)
            registered.scheme == candidate.scheme && registered.host == candidate.host &&
                registered.rawPath == candidate.rawPath && registered.rawQuery == candidate.rawQuery
        }
    }

    private fun callbackOrigin(redirect: String): String? {
        if (redirect.isEmpty()) return null
        val uri = URI(redirect)
        val defaultPort = if (uri.scheme == "https") 443 else 80
        val port = if (uri.port == -1 || uri.port == defaultPort) "" else ":${uri.port}"
        return "${uri.scheme}://${uri.host.lowercase(Locale.ROOT)}$port"
    }

    private val clients = mutableMapOf("vesper-chatgpt" to ClientRegistration(setOf(callback), "ChatGPT")).apply {
        registrations.entries.asSequence()
            .filter { (id, registration) ->
                val redirects = registration.redirects
                id.matches(Regex("[A-Za-z0-9_-]{43}")) &&
                    redirects.isNotEmpty() && redirects.all(::supportedCallback)
            }
            .take(127)
            .forEach { (id, registration) -> put(id, registration.copy(name = displayName(registration.name))) }
    }
    private var pending: Pending? = null
    private val codes = mutableMapOf<String, Timed>()
    private val tokens = mutableMapOf<String, Timed>()

    private val refreshTokens = mutableMapOf<String, Timed>()
    private fun hash(token: String) = encode(MessageDigest.getInstance("SHA-256").digest(token.toByteArray()))
    init {
        runCatching {
            val data = JSONObject(savedSessions ?: "{}")
            for ((name, target) in listOf("access" to tokens, "refresh" to refreshTokens)) {
                val rows = data.optJSONObject(name) ?: continue
                for (key in rows.keys()) {
                    val row = rows.getJSONObject(key)
                    val client = row.getString("client")
                    val expiry = row.getLong("expires")
                    if (expiry <= now() || client !in clients) continue
                    val permissions = row.getJSONArray("scopes")
                    val granted = (0 until permissions.length()).map { permissions.getString(it) }.toSet()
                    if (!scopes.containsAll(granted)) continue
                    target[key] = Timed(Grant(client, row.getString("redirect"), "", granted), expiry)
                }
            }
        }.onFailure { tokens.clear(); refreshTokens.clear() }
    }
    private fun persist() {
        fun rows(source: Map<String, Timed>) = JSONObject().apply {
            source.forEach { (key, value) ->
                if (value.grant.client in clients) put(key, JSONObject().put("client", value.grant.client)
                    .put("redirect", value.grant.redirect).put("scopes", JSONArray(value.grant.scopes))
                    .put("expires", value.expires))
            }
        }
        saveSessions(JSONObject().put("access", rows(tokens)).put("refresh", rows(refreshTokens)).toString())
    }
    fun closeConnection() { pending = null; codes.clear(); prompt(null) }

    fun clientCode(): String? {
        expire()
        if (tokens.size + codes.size >= 32) return null
        val token = secret()
        val client = "Vesper client " + java.util.UUID.randomUUID().toString()
        tokens[hash(token)] = Timed(Grant(client, "", "", setOf("playback.read", "queue.read")), now() + 3600000)
        return AccessCode.encode(AccessCode.Role.CLIENT, base, token)
    }

    fun authorizedClients(): List<AuthorizedClient> = (tokens.values + refreshTokens.values).filter { it.expires > now() }
        .groupBy { it.grant.client }.map { (id, grants) ->
            AuthorizedClient(id, grants.flatMap { it.grant.scopes }.toSet(),
                grants.mapNotNull { it.lastUsed }.maxOrNull(), grants.maxOf { it.expires }, clients[id]?.name)
        }.sortedByDescending { it.lastUsed ?: 0 }

    fun revokeClient(id: String) {
        tokens.entries.removeAll { it.value.grant.client == id }
        refreshTokens.entries.removeAll { it.value.grant.client == id }
        persist()
        codes.entries.removeAll { it.value.grant.client == id }
        if (pending?.grant?.client == id) {
            pending = null
            prompt(null)
        }
    }

    fun revoke() {
        pending = null
        codes.clear()
        tokens.clear()
        refreshTokens.clear()
        persist()
        prompt(null)
    }

    fun expire() {
        val time = now()
        codes.entries.removeAll { it.value.expires <= time }
        val expiredAccess = tokens.entries.removeAll { it.value.expires <= time }
        val expiredRefresh = refreshTokens.entries.removeAll { it.value.expires <= time }
        if (expiredAccess || expiredRefresh) persist()
        if ((pending?.expires ?: Long.MAX_VALUE) <= time) {
            pending = null
            prompt(null)
        }
    }

    fun decide(allow: Boolean) {
        expire()
        pending?.takeIf { it.approved == null }?.approved = allow
        prompt(null)
    }

    private fun error(name: String) = Reply(400, json("error" to name).toString(), diagnostic = name)
    suspend fun handle(r: Request): Reply = try {
        expire()
        route(r)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        error("invalid_request").copy(diagnostic = "invalid_request:${failure.javaClass.simpleName}")
    }

    private suspend fun route(r: Request): Reply {
        if (endpoints[r.path] != r.method) return Reply(405)
        val type = r.type.substringBefore(';').trim().lowercase(Locale.ROOT)
        return when (r.path) {
            "/.well-known/oauth-authorization-server" -> Reply(200, json(
                "issuer" to base, "authorization_response_iss_parameter_supported" to true,
                "authorization_endpoint" to "$base/authorize",
                "token_endpoint" to "$base/token", "registration_endpoint" to "$base/register",
                "response_types_supported" to JSONArray(listOf("code")),
                "grant_types_supported" to JSONArray(listOf("authorization_code", "refresh_token")),
                "token_endpoint_auth_methods_supported" to JSONArray(listOf("none")),
                "code_challenge_methods_supported" to JSONArray(listOf("S256")),
                "scopes_supported" to JSONArray(scopes)).toString())
            "/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/mcp" ->
                Reply(200, json("resource" to resource, "authorization_servers" to JSONArray(listOf(base)),
                    "scopes_supported" to JSONArray(scopes)).toString())
            "/register" -> {
                require(type == "application/json")
                val data = JSONObject(r.body)
                val redirects = data.optJSONArray("redirect_uris") ?: return error("invalid_redirect_uri")
                if (redirects.length() !in 1..8) return error("invalid_redirect_uri")
                val registered = (0 until redirects.length()).map { index ->
                    val uri = redirects.opt(index) as? String ?: return error("invalid_redirect_uri")
                    if (!supportedCallback(uri)) return error("invalid_redirect_uri")
                    uri
                }.toSet()
                if (data.optString("token_endpoint_auth_method", "none") != "none")
                    return error("invalid_client_metadata")
                if (clients.size >= 128) return Reply(429)
                val id = secret()
                val registration = ClientRegistration(registered, displayName(data.opt("client_name") as? String))
                saveRegistration(id, registration)
                clients[id] = registration
                Reply(201, json("client_id" to id, "redirect_uris" to JSONArray(registered),
                    "grant_types" to JSONArray(listOf("authorization_code", "refresh_token")),
                    "response_types" to JSONArray(listOf("code")),
                    "token_endpoint_auth_method" to "none").toString())
            }
            "/authorize" -> authorize(form(r.query))
            "/decision" -> decision(form(r.query)["ticket"])
            "/token" -> {
                require(type == "application/x-www-form-urlencoded")
                exchange(form(r.body))
            }
            else -> {
                val token = if (r.auth.startsWith("Bearer ", ignoreCase = true)) tokens[hash(r.auth.drop(7))] else null
                if (r.origin.isNotEmpty() && r.origin != base && r.origin != chatGptOrigin &&
                    r.origin != token?.grant?.redirect?.let(::callbackOrigin)) {
                    return Reply(403, diagnostic = "origin_rejected")
                }
                if (token == null) return Reply(401, headers = mapOf("WWW-Authenticate" to
                    "Bearer resource_metadata=\"$base/.well-known/oauth-protected-resource/mcp\""))
                if (type != "application/json") return Reply(415)
                token.lastUsed = now()
                rpc(r.body, token.grant.scopes, execute)
            }
        }
    }

    private fun authorize(p: Map<String, String>): Reply {
        val client = p.getValue("client_id")
        val redirect = p.getValue("redirect_uri")
        val registration = clients[client]
        require(registration != null && matchesRegisteredCallback(redirect, registration))
        val state = p["state"]?.let { URLEncoder.encode(it, "UTF-8") }
        // Bound the encoded value so it fits in the callback's Location header.
        if (state != null && state.length > 4096) {
            return error("invalid_request").copy(diagnostic = "oauth_state_too_long")
        }
        fun reject(name: String) = if (isChatGptCallback(redirect))
            authorizationResponse(redirect, "error=$name", state)
        else error(name)
        if (p["response_type"] != "code") return reject("unsupported_response_type")
        if (p.getOrDefault("resource", resource) != resource) return reject("invalid_target")
        val challenge = p["code_challenge"]
        if (p["code_challenge_method"] != "S256" || challenge == null ||
            !challenge.matches(Regex("[a-zA-Z0-9_-]{43}"))) return reject("invalid_request")
        val requested = (p["scope"] ?: defaultScope).split(" ").filter { it.isNotEmpty() }.toSet()
        if (requested.isEmpty() || !scopes.containsAll(requested)) return reject("invalid_scope")
        if (pending != null || codes.size + refreshTokens.size >= 32) return reject("temporarily_unavailable")
        val ticket = secret()
        pending = Pending(ticket, Grant(client, redirect, challenge, requested), state, now() + 120000)
        val callbackUri = URI(redirect)
        val name = if (isChatGptCallback(redirect)) "ChatGPT" else registration.name
        prompt(Consent(ticket.take(8), client, requested,
            "${callbackUri.scheme}://${callbackUri.rawAuthority}", name, host = base))
        return waiting(ticket)
    }

    private fun waiting(ticket: String) = Reply(200,
        """<!doctype html>
           <html lang="en"><head><meta charset="utf-8">
           <meta name="viewport" content="width=device-width, initial-scale=1">
           <meta http-equiv="refresh" content="3;url=/decision?ticket=$ticket">
           <title>Connect to Vesper</title><style>$oauthPageCss</style></head>
           <body><header>vesper.</header><main aria-labelledby="title">
           <h1 id="title">Approve on your phone</h1>
           <p>Match this code with the request in Vesper.</p>
           <p class="code">${ticket.take(8)}</p>
           <p class="waiting">Waiting for approval. This page will continue automatically.</p>
           </main></body></html>""", mapOf("Content-Type" to "text/html; charset=utf-8"))

    private fun decision(ticket: String?): Reply {
        val request = pending ?: return Reply(410)
        require(request.ticket == ticket)
        val approved = request.approved ?: return waiting(request.ticket)
        pending = null
        val result = if (approved) {
            val code = secret()
            codes[code] = Timed(request.grant, now() + 60000)
            "code=$code"
        } else "error=access_denied"
        return authorizationResponse(request.grant.redirect, result, request.encodedState)
    }

    private fun authorizationResponse(redirect: String, result: String, encodedState: String?): Reply {
        val issuer = URLEncoder.encode(base, "UTF-8")
        val stateParameter = encodedState?.let { "&state=$it" }.orEmpty()
        val separator = if ('?' in redirect) '&' else '?'
        return Reply(302, headers = mapOf("Location" to "$redirect$separator$result&iss=$issuer$stateParameter"))
    }

    private fun exchange(p: Map<String, String>): Reply {
        if (p["grant_type"] == "refresh_token") {
            val key = hash(p["refresh_token"] ?: return error("invalid_grant"))
            val session = refreshTokens[key] ?: return error("invalid_grant")
            if (session.grant.client != p["client_id"] || p.getOrDefault("resource", resource) != resource ||
                (p["scope"] != null && p["scope"]!!.split(' ').toSet() != session.grant.scopes)) return error("invalid_grant")
            refreshTokens.remove(key)
            return issueTokens(session.grant, session.expires)
        }
        require(p["grant_type"] == "authorization_code")
        val code = p.getValue("code")
        val grant = codes[code]?.grant ?: return error("invalid_grant")
        val verifier = p.getValue("code_verifier")
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        if (!verifier.matches(Regex("[a-zA-Z0-9._~-]{43,128}")) || encode(digest) != grant.challenge ||
            p["client_id"] != grant.client || p["redirect_uri"] != grant.redirect ||
            p.getOrDefault("resource", resource) != resource) return error("invalid_grant")
        codes.remove(code)
        return issueTokens(grant, now() + 30L * 24 * 60 * 60 * 1000)
    }
    private fun issueTokens(grant: Grant, expiry: Long): Reply {
        val token = secret()
        val refresh = secret()
        val accessExpiry = minOf(expiry, now() + 3600000)
        tokens[hash(token)] = Timed(grant, accessExpiry)
        refreshTokens[hash(refresh)] = Timed(grant, expiry)
        persist()
        return Reply(200, json("access_token" to token, "refresh_token" to refresh, "token_type" to "Bearer",
            "scope" to grant.scopes.joinToString(" "), "expires_in" to ((accessExpiry - now()) / 1000)).toString(),
            headers = mapOf("Cache-Control" to "no-store", "Pragma" to "no-cache"))
    }
}
