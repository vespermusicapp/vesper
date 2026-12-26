package `in`.nishantapps.vesper.integration.discord

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores only the app-scoped OAuth refresh credential, never the Discord password or access token. */
internal class DiscordSessionStore(context: Context, accountOnly:Boolean=false) {
    private val file = AtomicFile(File(context.noBackupFilesDir, if(accountOnly)"discord-account-refresh.bin" else "discord-refresh.bin"))
    private val alias = if(accountOnly)"vesper-discord-account-refresh" else "vesper-discord-oauth-refresh"
    fun exists(): Boolean = file.baseFile.exists()
    fun read(): ByteArray? = runCatching {
        val data = file.readFully()
        require(data.size in 29..16_384)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        cipher.doFinal(data, 12, data.size-12).takeIf { it.isNotEmpty() }
    }.getOrNull()
    fun write(token: ByteArray): Boolean = runCatching {
        require(token.isNotEmpty() && token.size <= 16_000)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(token)
        val out = file.startWrite()
        try { out.write(sealed); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
        true
    }.getOrDefault(false)
    fun clear() { runCatching { file.delete() }; runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) } } }
    private fun key(): SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(alias,null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
}
