package vesper.mcp

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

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

data class Consent(val number: String, val client: String, val scopes: Set<String>)
private data class Grant(
    val client: String, val redirect: String, val challenge: String, val scopes: Set<String>
)
private data class Pending(val ticket: String, val grant: Grant, val state: String?, val expires: Long,
                           var approved: Boolean? = null)
data class AuthorizedClient(val id: String, val scopes: Set<String>, val lastUsed: Long?,
                            val expires: Long)
private data class Timed(val grant: Grant, val expires: Long, var lastUsed: Long? = null)

// Confined to the Android main thread. One server instance per connection.
class DeviceServer(
    private val base: String,
    private val prompt: (Consent?) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    registrations: Map<String, Set<String>> = emptyMap(),
    private val saveRegistration: (String, Set<String>) -> Unit = { _, _ -> },
    private val execute: (String) -> String
) {
    private val callback = "https://chatgpt.com/connector_platform_oauth_redirect"
    private val resource = "$base/mcp"
    private val scopes = listOf("playback.read", "playback.control", "queue.read")
    private val connectorCallback = Regex("https://chatgpt\\.com/connector/oauth/[A-Za-z0-9_-]{1,128}")

    private fun supportedCallback(uri: String) = uri == callback || connectorCallback.matches(uri)
    private val clients = mutableMapOf("vesper-chatgpt" to setOf(callback)).apply {
        registrations.entries.asSequence()
            .filter { (id, redirects) ->
                id.matches(Regex("[A-Za-z0-9_-]{43}")) &&
                    redirects.isNotEmpty() && redirects.all(::supportedCallback)
            }
            .take(127)
            .forEach { (id, redirects) -> put(id, redirects) }
    }
    private var pending: Pending? = null
    private val codes = mutableMapOf<String, Timed>()
    private val tokens = mutableMapOf<String, Timed>()

    fun clientCode(): String? {
        expire()
        if (tokens.size + codes.size >= 32) return null
        val token = secret()
        val client = "Vesper client " + java.util.UUID.randomUUID().toString()
        tokens[token] = Timed(Grant(client, "", "", setOf("playback.read", "queue.read")), now() + 3600000)
        return AccessCode.encode(AccessCode.Role.CLIENT, base, token)
    }

    fun authorizedClients(): List<AuthorizedClient> = tokens.values
        .groupBy { it.grant.client }.map { (id, grants) ->
            AuthorizedClient(id, grants.flatMap { it.grant.scopes }.toSet(),
                grants.mapNotNull { it.lastUsed }.maxOrNull(), grants.maxOf { it.expires })
        }.sortedByDescending { it.lastUsed ?: 0 }

    fun revokeClient(id: String) {
        tokens.entries.removeAll { it.value.grant.client == id }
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
        prompt(null)
    }

    fun expire() {
        val time = now()
        codes.entries.removeAll { it.value.expires <= time }
        tokens.entries.removeAll { it.value.expires <= time }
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

    private fun error(name: String) = Reply(400, json("error" to name).toString())
    fun handle(r: Request): Reply = try {
        expire()
        route(r)
    } catch (_: Exception) {
        error("invalid_request")
    }

    private fun route(r: Request): Reply {
        if (endpoints[r.path] != r.method) return Reply(405)
        if (r.path == "/mcp" && r.origin.isNotEmpty() && r.origin != base) return Reply(403)
        val type = r.type.substringBefore(';').trim()
        return when (r.path) {
            "/.well-known/oauth-authorization-server" -> Reply(200, json(
                "issuer" to base, "authorization_response_iss_parameter_supported" to true,
                "authorization_endpoint" to "$base/authorize",
                "token_endpoint" to "$base/token", "registration_endpoint" to "$base/register",
                "response_types_supported" to JSONArray(listOf("code")),
                "grant_types_supported" to JSONArray(listOf("authorization_code")),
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
                saveRegistration(id, registered)
                clients[id] = registered
                Reply(201, json("client_id" to id, "redirect_uris" to JSONArray(registered),
                    "grant_types" to JSONArray(listOf("authorization_code")),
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
                val token = if (r.auth.startsWith("Bearer ")) tokens[r.auth.drop(7)] else null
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
        require(clients[client]?.contains(redirect) == true)
        val state = p["state"]
        require(state == null || state.length <= 1024)
        fun reject(name: String) = authorizationResponse(redirect, "error=$name", state)
        if (p["response_type"] != "code") return reject("unsupported_response_type")
        if (p.getOrDefault("resource", resource) != resource) return reject("invalid_target")
        val challenge = p["code_challenge"]
        if (p["code_challenge_method"] != "S256" || challenge == null ||
            !challenge.matches(Regex("[a-zA-Z0-9_-]{43}"))) return reject("invalid_request")
        val requested = (p["scope"] ?: scopes.first()).split(" ").filter { it.isNotEmpty() }.toSet()
        if (requested.isEmpty() || !scopes.containsAll(requested)) return reject("invalid_scope")
        if (pending != null || codes.size + tokens.size >= 32) return reject("temporarily_unavailable")
        val ticket = secret()
        pending = Pending(ticket, Grant(client, redirect, challenge, requested), state, now() + 120000)
        prompt(Consent(ticket.take(8), client, requested))
        return waiting(ticket)
    }

    private fun waiting(ticket: String) = Reply(200,
        """<!doctype html><meta http-equiv="refresh" content="3;url=/decision?ticket=$ticket">
           <title>Vesper</title><h1>Open Vesper</h1>
           Approve only if the code on your phone matches <b>${ticket.take(8)}</b>.
           Return here after approval.""", mapOf("Content-Type" to "text/html; charset=utf-8"))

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
        return authorizationResponse(request.grant.redirect, result, request.state)
    }

    private fun authorizationResponse(redirect: String, result: String, state: String?): Reply {
        val issuer = URLEncoder.encode(base, "UTF-8")
        val stateParameter = state?.let { "&state=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
        return Reply(302, headers = mapOf("Location" to "$redirect?$result&iss=$issuer$stateParameter"))
    }

    private fun exchange(p: Map<String, String>): Reply {
        require(p["grant_type"] == "authorization_code")
        val code = p.getValue("code")
        val grant = codes[code]?.grant ?: return error("invalid_grant")
        val verifier = p.getValue("code_verifier")
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())
        if (!verifier.matches(Regex("[a-zA-Z0-9._~-]{43,128}")) || encode(digest) != grant.challenge ||
            p["client_id"] != grant.client || p["redirect_uri"] != grant.redirect ||
            p.getOrDefault("resource", resource) != resource) return error("invalid_grant")
        codes.remove(code)
        val token = secret()
        tokens[token] = Timed(grant, now() + 3600000)
        return Reply(200, json("access_token" to token, "token_type" to "Bearer",
            "scope" to grant.scopes.joinToString(" "), "expires_in" to 3600).toString())
    }
}
