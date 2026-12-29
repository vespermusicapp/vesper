package `in`.nishantapps.vesper.integration.discord

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import `in`.nishantapps.vesper.MainActivity
import android.os.SystemClock
import android.util.Base64
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection

internal object DiscordAccountConfig {
    const val CLIENT_ID="1586045149371179050"
    const val SCHEME="vesper-discord-1586045149371179050"
    const val REDIRECT="$SCHEME:/authorize/callback"
    const val ROLE_KEY="vesper_connected"
    const val ROLE_SCOPE="role_connections.write"
    // Disabled until a confidential OAuth backend is available; Discord forbids role_connections.write with PKCE.
    const val LINKED_ROLES_ENABLED=false
    fun oauthScope(shareStats:Boolean):String =
        if(LINKED_ROLES_ENABLED && shareStats)"identify $ROLE_SCOPE" else "identify"
}

/** Self-reported local aggregates for a community connection, never proof of eligibility. */
internal data class DiscordListeningStats(val minutes:Long,val plays:Int,val unique:Int,val activeDays:Int) {
    fun metadata()=JSONObject().put(DiscordAccountConfig.ROLE_KEY,"1")
        .put("minutes_30d",minutes.coerceAtLeast(0).toString())
        .put("plays_30d",plays.coerceAtLeast(0).toString())
        .put("unique_tracks_30d",unique.coerceAtLeast(0).toString())
        .put("active_days_30d",activeDays.coerceIn(0,30).toString())
}

internal enum class DiscordAccountStatus { DISCONNECTED, AUTHORIZING, CONNECTING, CONNECTED, ERROR }
internal data class DiscordAccountState(
    val status:DiscordAccountStatus=DiscordAccountStatus.DISCONNECTED,
    val username:String="",
    val avatar:String?=null,
    val roleConnected:Boolean=false,
    val roleError:Boolean=false,
    val saved:Boolean=false
)

/** Public-client OAuth2 authorization code + PKCE. Never accesses a user session token,
 * Discord Gateway, or undocumented RPC endpoints. The scoped access token is memory-only. */
internal object DiscordAccountOAuth {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val _state=MutableStateFlow(DiscordAccountState())
    val state=_state.asStateFlow()
    private data class Pending(val state:String,val verifier:String,val stats:DiscordListeningStats?,val expires:Long)
    private data class Token(val access:String,val refresh:String?,val scopes:Set<String>)
    private data class Profile(val username:String,val avatar:String?)
    private var pending:Pending?=null
    @Volatile private var generation=0L
    private val storageLock=Any()
    private val _openSettings=MutableStateFlow(false)
    val openSettings=_openSettings.asStateFlow()
    fun requestSettings(){_openSettings.value=true}
    fun consumeSettings(){_openSettings.value=false}
    private var access:Token?=null
    private var job:Job?=null
    private var initialized=false
    private var timeoutJob:Job?=null
    private var roleAuthorizationBase:DiscordAccountState?=null

    // A failed additional scope grant must not disconnect the already linked account.
    private fun authorizationFailed() {
        val previous=roleAuthorizationBase
        roleAuthorizationBase=null
        _state.value=if(previous!=null && access!=null)previous.copy(roleError=true)
            else _state.value.copy(status=DiscordAccountStatus.ERROR)
    }

    fun restore(context:Context) {
        if(initialized)return
        initialized=true
        val store=DiscordSessionStore(context.applicationContext,accountOnly=true)
        if(!store.exists())return
        val raw=store.read()
        if(raw==null) {store.clear();return}
        val refresh=try {raw.toString(Charsets.UTF_8)}finally{raw.fill(0)}
        val id=++generation
        _state.value=DiscordAccountState(status=DiscordAccountStatus.CONNECTING,saved=true)
        job=scope.launch {
            try {
                val token=withContext(Dispatchers.IO){exchange(mapOf("grant_type" to "refresh_token","refresh_token" to refresh)+
                        (if(!DiscordAccountConfig.LINKED_ROLES_ENABLED)mapOf("scope" to "identify") else emptyMap()))}
                complete(context.applicationContext,id,token,null)
            } catch(e:CancellationException){throw e}
              catch(e:Exception){
                if(id==generation) {
                    if(e is DiscordHttpError && e.code in setOf(400,401))store.clear()
                    _state.value=DiscordAccountState(status=DiscordAccountStatus.ERROR,saved=store.exists())
                }
            }
        }
    }

    fun connect(context:Context,stats:DiscordListeningStats?=null) {
        if(stats!=null && (!DiscordAccountConfig.LINKED_ROLES_ENABLED ||
                _state.value.status!=DiscordAccountStatus.CONNECTED || access==null))return
        roleAuthorizationBase=if(stats!=null)_state.value else null
        initialized=true
        val id=++generation
        job?.cancel()
        timeoutJob?.cancel()
        val state=randomValue()
        val verifier=randomValue()
        pending=Pending(state,verifier,stats,SystemClock.elapsedRealtime()+300_000L)
        val url=Uri.parse("https://discord.com/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id",DiscordAccountConfig.CLIENT_ID)
            .appendQueryParameter("response_type","code")
            .appendQueryParameter("redirect_uri",DiscordAccountConfig.REDIRECT)
            .appendQueryParameter("scope",DiscordAccountConfig.oauthScope(stats!=null))
            .appendQueryParameter("state",state)
            .appendQueryParameter("code_challenge",challenge(verifier))
            .appendQueryParameter("code_challenge_method","S256").build()
        _state.value=_state.value.copy(status=DiscordAccountStatus.AUTHORIZING,roleError=false)
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW,url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            timeoutJob=scope.launch {
                delay(300_000L)
                if(id==generation && pending!=null){pending=null;authorizationFailed()}
            }
        } catch(_:Exception){
            pending=null
            authorizationFailed()
        }
    }

    fun cancelAuthorization(context:Context) {
        if(_state.value.status !in setOf(DiscordAccountStatus.AUTHORIZING,DiscordAccountStatus.CONNECTING))return
        ++generation
        pending=null
        timeoutJob?.cancel()
        job?.cancel()
        val previous=roleAuthorizationBase
        roleAuthorizationBase=null
        if(previous!=null && access!=null) {
            _state.value=previous
            return
        }
        access=null
        val saved=DiscordSessionStore(context.applicationContext,accountOnly=true).exists()
        _state.value=DiscordAccountState(saved=saved)
    }

    /** Returns true only for a callback matching a pending, unexpired PKCE request. */
    fun callback(context:Context,uri:Uri?):Boolean {
        val request=pending ?: return false
        if(uri==null || uri.scheme!=DiscordAccountConfig.SCHEME || uri.authority!=null ||
            uri.path!="/authorize/callback" || uri.fragment!=null ||
            SystemClock.elapsedRealtime()>request.expires)return false
        val states=uri.getQueryParameters("state")
        if(states.size!=1 || !MessageDigest.isEqual(states.single().toByteArray(),request.state.toByteArray()))return false
        pending=null
        timeoutJob?.cancel()
        val codes=uri.getQueryParameters("code")
        if(uri.getQueryParameter("error")!=null || codes.size!=1 || codes.single().isBlank() || codes.single().length>2048) {
            authorizationFailed()
            return true
        }
        val id=generation
        _state.value=_state.value.copy(status=DiscordAccountStatus.CONNECTING)
        job=scope.launch {
            try {
                val token=withContext(Dispatchers.IO){exchange(mapOf(
                    "grant_type" to "authorization_code","code" to codes.single(),
                    "redirect_uri" to DiscordAccountConfig.REDIRECT,"code_verifier" to request.verifier))}
                complete(context.applicationContext,id,token,request.stats)
            } catch(e:CancellationException){throw e}
              catch(_:Exception){if(id==generation)authorizationFailed()}
        }
        return true
    }

    private suspend fun complete(context:Context,id:Long,token:Token,stats:DiscordListeningStats?) {
        require("identify" in token.scopes)
        val profile=withContext(Dispatchers.IO){profile(token)}
        if(id!=generation)return
        val store=DiscordSessionStore(context,accountOnly=true)
        val saved=withContext(Dispatchers.IO){
            synchronized(storageLock) {
                if(id!=generation)false else {
                    val bytes=token.refresh?.toByteArray(Charsets.UTF_8)
                    if(bytes==null){store.clear();false} else try{
                        val written=store.write(bytes)
                        if(!written)store.clear()
                        written
                    }finally{bytes.fill(0)}
                }
            }
        }
        if(id!=generation)return
        access=token.copy(refresh=null)
        roleAuthorizationBase=null
        val hasRoleScope=DiscordAccountConfig.LINKED_ROLES_ENABLED && DiscordAccountConfig.ROLE_SCOPE in token.scopes
        _state.value=DiscordAccountState(if(hasRoleScope)DiscordAccountStatus.CONNECTING else DiscordAccountStatus.CONNECTED,
            profile.username,profile.avatar,saved=saved)
        if(hasRoleScope) {
            try {
                val connected=withContext(Dispatchers.IO) {
                    if(stats!=null) {
                        val body=JSONObject().put("platform_name","Vesper Music")
                            .put("metadata",stats.metadata())
                        request("PUT",rolePath,token.access,body.toString(),"application/json")
                    }
                    val role=request("GET",rolePath,token.access)
                    role.optJSONObject("metadata")?.optString(DiscordAccountConfig.ROLE_KEY)=="1"
                }
                if(id==generation)_state.value=_state.value.copy(status=DiscordAccountStatus.CONNECTED,roleConnected=connected,roleError=stats!=null && !connected)
            } catch(e:CancellationException){throw e}
              catch(_:Exception){if(id==generation)_state.value=_state.value.copy(status=DiscordAccountStatus.CONNECTED,roleError=stats!=null)}
        } else if(DiscordAccountConfig.LINKED_ROLES_ENABLED && stats!=null && id==generation)_state.value=_state.value.copy(roleError=true)
    }

    fun disconnect(context:Context) {
        ++generation
        pending=null
        job?.cancel()
        timeoutJob?.cancel()
        roleAuthorizationBase=null
        access=null
        synchronized(storageLock){DiscordSessionStore(context.applicationContext,accountOnly=true).clear()}
        _state.value=DiscordAccountState()
    }

    /** Only a separate explicit user action removes the Discord-side connection. */
    fun removeRole() {
        if(!DiscordAccountConfig.LINKED_ROLES_ENABLED)return
        val token=access?.takeIf{DiscordAccountConfig.ROLE_SCOPE in it.scopes} ?: return
        val id=++generation
        job?.cancel()
        _state.value=_state.value.copy(status=DiscordAccountStatus.CONNECTING,roleError=false)
        job=scope.launch {
            try {
                withContext(Dispatchers.IO){
                    try { request("DELETE",rolePath,token.access) }
                    catch(e:DiscordHttpError){if(e.code!=404)throw e}
                }
                if(id==generation)_state.value=_state.value.copy(status=DiscordAccountStatus.CONNECTED,roleConnected=false)
            }catch(e:CancellationException){throw e}
             catch(_:Exception){if(id==generation)_state.value=_state.value.copy(status=DiscordAccountStatus.CONNECTED,roleError=true)}
        }
    }

    private val rolePath="/users/@me/applications/${DiscordAccountConfig.CLIENT_ID}/role-connection"
    private fun randomValue():String=Base64.encodeToString(ByteArray(32).also{SecureRandom().nextBytes(it)},Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun challenge(verifier:String):String=Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun exchange(params:Map<String,String>):Token {
        val form=(params+("client_id" to DiscordAccountConfig.CLIENT_ID)).entries.joinToString("&") {
            URLEncoder.encode(it.key,"UTF-8")+"="+URLEncoder.encode(it.value,"UTF-8")
        }
        val json=request("POST","/oauth2/token",body=form,type="application/x-www-form-urlencoded")
        require(json.optString("token_type").equals("Bearer",ignoreCase=true))
        val access=json.optString("access_token").also{require(it.isNotBlank())}
        return Token(access,json.optString("refresh_token").takeIf{it.isNotBlank()},json.optString("scope").split(' ').filter{it.isNotBlank()}.toSet())
    }
    private fun profile(token:Token):Profile {
        val json=request("GET","/users/@me",token.access)
        val id=json.optString("id")
        val username=json.optString("username").also{require(it.isNotBlank())}
        val hash=json.optString("avatar").takeIf{it.matches(Regex("(?:a_)?[a-fA-F0-9]{32}"))}
        val avatar=if(id.matches(Regex("[0-9]{16,20}")) && hash!=null) safeDiscordAvatar("https://cdn.discordapp.com/avatars/$id/$hash.png") else null
        return Profile(username,avatar)
    }
    private class DiscordHttpError(val code:Int):Exception()
    private fun request(method:String,path:String,bearer:String?=null,body:String?=null,type:String?=null):JSONObject {
        val c=URL("https://discord.com/api/v10"+path).openConnection() as HttpsURLConnection
        try {
            c.instanceFollowRedirects=false
            c.connectTimeout=10_000
            c.readTimeout=10_000
            c.requestMethod=method
            c.setRequestProperty("Accept","application/json")
            c.setRequestProperty("User-Agent","VesperMusic/DiscordAccountLink")
            if(bearer!=null)c.setRequestProperty("Authorization","Bearer $bearer")
            if(body!=null){
                c.doOutput=true
                c.setRequestProperty("Content-Type",requireNotNull(type))
                val bytes=body.toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use{it.write(bytes)}
            }
            val code=c.responseCode
            if(code !in 200..299)throw DiscordHttpError(code)
            if(code==204)return JSONObject()
            val raw=c.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(4096)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=128*1024);out.write(buffer,0,n)}
                out.toString("UTF-8")
            }
            return if(raw.isBlank())JSONObject() else JSONObject(raw)
        }finally{c.disconnect()}
    }
}

/** Exported only for the registered exact callback scheme; state and PKCE checked in the manager. */
class DiscordAccountCallbackActivity:Activity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val uri=intent?.data
        if(DiscordAccountConfig.LINKED_ROLES_ENABLED && uri!=null && uri.scheme==DiscordAccountConfig.SCHEME && uri.authority==null && uri.path=="/linked-roles" &&
            uri.query==null && uri.fragment==null) {
            // Navigation only: opening a verification link never authorizes or publishes anything.
            DiscordAccountOAuth.requestSettings()
            startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } else if(DiscordAccountOAuth.callback(applicationContext,uri)) {
            // A validated return opens Vesper, not its Discord detail page. Only a successful
            // token exchange and account profile can advance the integration directory.
            startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
