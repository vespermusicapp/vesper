package `in`.nishantapps.vesper.integration.mcp

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit

internal const val PAIRING_ORIGIN = "https://vesper-mcp.onrender.com"
internal const val PAIRING_HOST = "vesper-mcp.onrender.com"
internal val pairingToken = Regex("[A-Za-z0-9_-]{43}")
internal val deviceCredentialPattern = Regex("vesper-device-v1[.][A-Za-z0-9_-]{43}")
internal fun pairingBase64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
internal fun pairingDigest(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
internal fun pairingCode(challenge: String): String =
    pairingDigest(challenge.toByteArray(Charsets.UTF_8)).take(4).joinToString("") { "%02X".format(it.toInt() and 255) }
internal fun pairingMessage(challenge: String, installationId: String): ByteArray =
    "vesper-pairing-v1\n$PAIRING_ORIGIN\n$challenge\n$installationId".toByteArray(Charsets.UTF_8)

internal fun pairingChallenge(uri: Uri?): String? {
    if (uri == null || uri.scheme != "https" || uri.encodedAuthority != PAIRING_HOST ||
        uri.encodedPath != "/connect/app" || uri.encodedQuery != null) return null
    return uri.encodedFragment?.takeIf(pairingToken::matches)
}

/** One identity per clean install. No hardware IDs, exported private keys, or backups. */
internal class PairingIdentity(private val context: Context) {
    @Synchronized fun proof(challenge: String): JSONObject {
        require(pairingToken.matches(challenge))
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val marker = AtomicFile(File(context.noBackupFilesDir, "mcp_installation_v1"))
        val savedAlias = runCatching { marker.openRead().use { it.readBytes().toString(Charsets.UTF_8) } }
            .getOrNull()?.takeIf { it.matches(Regex("vesper-mcp-[a-f0-9-]{36}")) }
        val alias = savedAlias?.takeIf { store.containsAlias(it) } ?: run {
            val fresh = "vesper-mcp-" + UUID.randomUUID()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(fresh, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
            }.generateKeyPair()
            val out = marker.startWrite()
            try {
                out.write(fresh.toByteArray(Charsets.UTF_8))
                marker.finishWrite(out)
            } catch (failure: Exception) {
                marker.failWrite(out)
                store.deleteEntry(fresh)
                throw failure
            }
            fresh
        }
        val publicKey = store.getCertificate(alias).publicKey.encoded
        val id = pairingBase64(pairingDigest(publicKey))
        val signature = Signature.getInstance("SHA256withECDSA").apply {
            initSign(store.getKey(alias, null) as java.security.PrivateKey)
            update(pairingMessage(challenge, id))
        }.sign()
        return JSONObject().put("challenge", challenge).put("installationId", id)
            .put("publicKey", pairingBase64(publicKey)).put("signature", pairingBase64(signature))
    }
}

/** Only the known HTTPS gateway is ever contacted; redirects and caches are disabled. */
internal class PairingApi(context: Context) {
    private val identity = PairingIdentity(context.applicationContext)
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS).build()
    private fun request(path: String, body: JSONObject, credential: String? = null): Boolean {
        val builder = Request.Builder().url("$PAIRING_ORIGIN/connect/$path")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        if (credential != null) builder.header("Authorization", "Bearer $credential")
        return client.newCall(builder.build()).execute().use { it.code == 204 }
    }
    // Gateway must only issue credentials for previously authorized installation keys.
    // A new key is not proof of authorization; unknown installations must pair normally.
    fun authenticateDevice(): String? {
        val challenge = client.newCall(Request.Builder()
            .url("$PAIRING_ORIGIN/connect/device/challenge")
            .post("{}".toRequestBody("application/json".toMediaType())).build()).execute().use {
            if (!it.isSuccessful) return null
            JSONObject(it.body.string()).optString("challenge").takeIf(pairingToken::matches)
        } ?: return null
        val proof = identity.proof(challenge)
        return client.newCall(Request.Builder().url("$PAIRING_ORIGIN/connect/device/authenticate")
            .post(proof.toString().toRequestBody("application/json".toMediaType())).build()).execute().use {
            if (!it.isSuccessful) null
            else JSONObject(it.body.string()).optString("credential").takeIf(deviceCredentialPattern::matches)
        }
    }

    fun validate(challenge: String): Boolean =
        request("validate", JSONObject().put("challenge", challenge))
    fun enroll(challenge: String): String? {
        val body = identity.proof(challenge)
        val request = Request.Builder().url("$PAIRING_ORIGIN/connect/enroll")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return client.newCall(request).execute().use {
            if (!it.isSuccessful) null
            else JSONObject(it.body.string()).optString("credential").takeIf(deviceCredentialPattern::matches)
        }
    }
    fun complete(challenge: String, credential: String): Boolean {
        require(deviceCredentialPattern.matches(credential))
        return request("complete", identity.proof(challenge), credential)
    }
}
