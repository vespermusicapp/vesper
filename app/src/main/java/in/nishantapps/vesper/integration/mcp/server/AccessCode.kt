package vesper.mcp

import java.util.Base64

internal data class AccessCode(val role: Role, val origin: String, val credential: String) {
    enum class Role(val label: String, val credentialPattern: Regex) {
        ADMIN("admin", Regex("[a-f0-9]{64}")),
        CLIENT("client", Regex("[A-Za-z0-9_-]{43}"))
    }

    companion object {
        fun encode(role: Role, origin: String, credential: String): String {
            val host = Base64.getUrlEncoder().withoutPadding().encodeToString(origin.toByteArray(Charsets.UTF_8))
            return "vesper-v1.${role.label}.$host.$credential"
        }

        fun parse(text: String): AccessCode? {
            if (text.length > 2048) return null
            val (version, label, host, credential) = text.trim().split('.').takeIf { it.size == 4 }
                ?: return null
            if (version != "vesper-v1") return null
            val role = Role.entries.firstOrNull { it.label == label } ?: return null
            if (!role.credentialPattern.matches(credential)) return null
            val origin = runCatching { String(Base64.getUrlDecoder().decode(host), Charsets.UTF_8) }.getOrNull()
                ?: return null
            return AccessCode(role, origin, credential)
        }
    }
}
