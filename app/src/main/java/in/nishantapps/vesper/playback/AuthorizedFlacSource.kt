package `in`.nishantapps.vesper.playback

import `in`.nishantapps.vesper.data.monochrome.MONOCHROME_API
import `in`.nishantapps.vesper.data.monochrome.MonochromeSession
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import okhttp3.OkHttpClient
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/** The credential is for the Monochrome playback origin only. Never place it in MediaItem or logs. */
internal object AuthorizedFlacEndpoint {
    private val safeId = Regex("(?:x:)?[A-Za-z0-9_-]{1,128}")
    private fun enc(value: String) = URLEncoder.encode(value,"UTF-8")
    fun unsigned(id: String): String? = id.takeIf(safeId::matches)?.let {
        MONOCHROME_API + "/listen/" + enc(it) + "?q=lossless"
    }
    fun signed(id: String, token: String, expiry: Long, now: Long): String? {
        if (token.isBlank() || expiry <= now) return null
        return unsigned(id)?.plus("&s=" + enc(token))
    }
    fun diagnostic(id: String): String? = unsigned(id)?.plus("&s=<redacted>")
}

internal class AuthorizedFlacFailure(val reason: String) : IOException("Authorized FLAC route failed: $reason")

internal fun redactedFlacRedirectUrl(url: HttpUrl): String {
    val endpoint = when {
        url.encodedPath == "/videoplayback" || url.encodedPath.startsWith("/videoplayback/") -> "/videoplayback"
        url.encodedPath.startsWith("/api/manifest/") -> "/api/manifest/[redacted]"
        url.encodedPath.startsWith("/manifest/") -> "/manifest/[redacted]"
        else -> "/[redacted]"
    }
    return "https://${url.host}$endpoint" + if (url.encodedQuery != null) "?[redacted]" else ""
}

/** Reject redirects so the session cannot travel to another origin. */
@UnstableApi
internal object AuthorizedFlacTransport {
    private const val MAX_REDIRECTS = 5
    private val apiHost = java.net.URI(MONOCHROME_API).host
    private val redirectTargets = mutableMapOf<String, HttpUrl>()
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun hasSession(session: MonochromeSession): Boolean = session.isFresh()

    @Synchronized
    internal fun redirectTarget(id: String): HttpUrl? = redirectTargets[id]

    internal fun redirectTarget(current: HttpUrl, location: String?, sessionToken: String): HttpUrl? {
        val target = location?.let(current::resolve) ?: return null
        if (!target.isHttps || target.port != 443 || target.username.isNotEmpty() || target.password.isNotEmpty())
            return null
        val monochromeHost = target.host == apiHost ||
            target.host.endsWith(".monochrome.st") ||
            target.host == "monochrome.st"
        if (!monochromeHost && target.queryParameter("s") == sessionToken) {
            return target.newBuilder().removeAllQueryParameters("s").build()
        }
        return target
    }

    fun open(id: String, range: String?, session: MonochromeSession): Response {
        val now = System.currentTimeMillis()/1000L
        val sessionToken = session.current()
        val signed = AuthorizedFlacEndpoint.signed(id,sessionToken,session.expiresAt(),now)
            ?: throw AuthorizedFlacFailure("session_unavailable")
        var request = Request.Builder().url(signed)
            .header("Accept","audio/flac, application/octet-stream")
            .header("Accept-Encoding","identity")
            .apply { if (range != null) header("Range",range) }.build()
        debugPlayback("authorized_flac_request endpoint=" + AuthorizedFlacEndpoint.diagnostic(id) +
            " range=" + (range != null))
        for (redirectCount in 0..MAX_REDIRECTS) {
            val response = try { client.newCall(request).execute() }
            catch (e: Exception) {
                throw AuthorizedFlacFailure(if(recoveryFailure(e)==RecoveryFailure.TRANSIENT)"connection" else "connection_rejected")
            }
            if (response.code == 200 || response.code == 206) return response
            if (response.code in 300..399) {
                val target = redirectTarget(response.request.url,response.header("Location"),sessionToken)
                response.close()
                if (target == null) throw AuthorizedFlacFailure("redirect_rejected")
                if (redirectCount == MAX_REDIRECTS) throw AuthorizedFlacFailure("redirect_limit")
                debugPlayback("authorized_flac_redirect target=" + redactedFlacRedirectUrl(target))
                request = request.newBuilder().url(target).build()
                continue
            }
            val code = response.code
            val firstParty = response.request.url.host == apiHost
            response.close()
            if (code == 401 && firstParty) session.invalidate()
            debugPlayback("authorized_flac_http_error status=$code source=" +
                if (firstParty) "monochrome" else "redirect")
            val reason = if (code == 401) {
                if (firstParty) "http_401_monochrome" else "http_401_redirect"
            } else "http_$code"
            throw AuthorizedFlacFailure(reason)
        }
        throw AuthorizedFlacFailure("redirect_limit")
    }

    /** Read only the native FLAC marker and STREAMINFO in the existing verification request. */
    fun probe(id: String, session: MonochromeSession): FlacProbeResult =
        try {
            open(id,"bytes=0-41",session).use { res ->
                val body = res.body
                val input = body.source()
                val prefix = try { input.readByteArray(4) }
                    catch (_: IOException) { throw AuthorizedFlacFailure("short_header") }
                if (!prefix.contentEquals(byteArrayOf(0x66,0x4c,0x61,0x43)))
                    throw AuthorizedFlacFailure("not_flac")
                // Missing STREAMINFO diagnostics must not block an otherwise verified route.
                val info=try { parseFlacStreamInfo(prefix+input.readByteArray(38)) }
                    catch (_: IOException) { null }
                val total=if(res.header("Content-Encoding").let { it==null || it.equals("identity",true) })
                    flacObjectLength(res.header("Content-Range"),body.contentLength(),res.code==200) else null
                val proof=if(info!=null && res.code==206)
                    flacReuseProof(res.headers.toMultimap(),flacFingerprint(res.request.url.toString()),
                        false,0,body.contentLength(),System.currentTimeMillis()) else null
                FlacProbeResult(metadata=FlacMetadataSnapshot(info,total),reuseProof=proof)
            }
        } catch (e: AuthorizedFlacFailure) {
            if (e.reason == "http_401_redirect") {
                FlacProbeResult(redirect=redirectTarget(id) ?: throw e)
            } else throw e
        }
}

internal data class FlacProbeResult(val redirect:HttpUrl?=null,
    val metadata:FlacMetadataSnapshot=FlacMetadataSnapshot(),val reuseProof:FlacReuseProof?=null)

/** Stable, credential-free URI is exposed to Media3; signed requests stay inside this source. */
@UnstableApi
internal class AuthorizedFlacDataSource(
   private val id: String,
   private val session: MonochromeSession
) : BaseDataSource(true) {
    private var response: Response? = null
    private var input: InputStream? = null
    private var spec: DataSpec? = null
    private var remaining = C.LENGTH_UNSET.toLong()
    var reuseProof:FlacReuseProof?=null
        private set
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val range = if (dataSpec.position > 0 || dataSpec.length >= 0) {
            val end = if (dataSpec.length >= 0) max(dataSpec.position, dataSpec.position+dataSpec.length-1).toString() else ""
            "bytes=${dataSpec.position}-$end"
        } else null
        val res = AuthorizedFlacTransport.open(id,range,session)
        try {
            if (dataSpec.position > 0 && res.code != 206) throw AuthorizedFlacFailure("range_unsupported")
            if (res.code == 206) {
                val start = Regex("""bytes (\d+)-\d+/(?:\d+|\*)""").matchEntire(res.header("Content-Range").orEmpty())
                    ?.groupValues?.get(1)?.toLongOrNull()
                if (start != dataSpec.position) throw AuthorizedFlacFailure("range_mismatch")
            }
            val body = res.body
            val length = body.contentLength()
            reuseProof=flacReuseProof(res.headers.toMultimap(),flacFingerprint(res.request.url.toString()),
                res.code==200,dataSpec.position,length,System.currentTimeMillis())
            remaining = if(dataSpec.length >= 0 && length >= 0) min(dataSpec.length,length)
                else if(dataSpec.length >= 0) dataSpec.length else length
            input = body.byteStream()
            response = res
            spec = dataSpec
            transferStarted(dataSpec)
            return remaining
        } catch (e: Exception) {
            res.close()
            throw if(e is AuthorizedFlacFailure) e else AuthorizedFlacFailure("invalid_response")
        }
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if(length == 0) return 0
        if(remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = try { checkNotNull(input).read(buffer,offset,if(remaining >= 0) min(remaining,length.toLong()).toInt() else length) }
            catch (e: Exception) {
                throw AuthorizedFlacFailure(if(recoveryFailure(e)==RecoveryFailure.TRANSIENT)"read_failed" else "read_rejected")
            }
        if(count < 0) {
            if(remaining > 0) throw AuthorizedFlacFailure("truncated")
            return C.RESULT_END_OF_INPUT
        }
        if(count > 0) {
            if(remaining >= 0) remaining -= count
            bytesTransferred(count)
        }
        return count
    }
    override fun getUri(): Uri? = spec?.uri
    override fun getResponseHeaders(): Map<String,List<String>> = response?.headers?.toMultimap()?.filterKeys { key -> key.equals("Content-Range",true) || key.equals("Content-Length",true) || key.equals("Content-Encoding",true) }.orEmpty()
    override fun close() {
        try { response?.close() } finally {
            response=null; input=null;reuseProof=null
            if(spec != null) { spec=null; transferEnded() }
        }
    }
}
