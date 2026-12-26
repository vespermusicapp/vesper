package `in`.nishantapps.vesper.integration.discord

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection

/** Load only the connected user's SDK-provided avatar, in memory, without redirects or credentials. */
internal fun safeDiscordAvatar(raw: String?): String? {
    val uri = runCatching { URI(raw ?: return null) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.host != "cdn.discordapp.com" || uri.userInfo != null || uri.port != -1 || uri.rawFragment != null) return null
    val path=uri.rawPath.orEmpty()
    if (!path.matches(Regex("/(avatars/[0-9]{16,20}/(?:a_)?[a-fA-F0-9]{32}|embed/avatars/[0-9]{1,2})\\.(png|webp|jpg|jpeg|gif)"))) return null
    return "https://cdn.discordapp.com$path?size=128"
}
internal fun loadDiscordAvatar(url: String?): Bitmap? = runCatching {
    val safe=safeDiscordAvatar(url) ?: return null
    val connection=(URI(safe).toURL().openConnection() as HttpsURLConnection).apply {
        instanceFollowRedirects=false; connectTimeout=5000; readTimeout=5000; useCaches=false
    }
    try {
        if(connection.responseCode!=200 || connection.contentLength>262_144) return null
        val data=connection.inputStream.use { input ->
            val out=ByteArrayOutputStream(); val buffer=ByteArray(8192)
            while(true) { val n=input.read(buffer); if(n<0) break; if(out.size()+n>262_144) return null; out.write(buffer,0,n) }
            out.toByteArray()
        }
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(data,0,data.size,bounds)
        if(bounds.outWidth !in 1..512 || bounds.outHeight !in 1..512) return null
        BitmapFactory.decodeByteArray(data,0,data.size)
    } finally { connection.disconnect() }
}.getOrNull()
