package `in`.nishantapps.vesper.data.fonts

import android.content.Context
import android.graphics.Typeface
import android.util.AtomicFile
import androidx.compose.ui.text.font.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.URL
import java.net.URLEncoder
import java.net.HttpURLConnection

internal data class ActiveFont(val name:String,val family:FontFamily,val license:String,val licenseName:String)

internal object GoogleFontStore {
    private const val FILE_LIMIT=24*1024*1024
    private const val TOTAL_LIMIT=96L*1024*1024
    private val lock=Mutex()
    private val catalogLock=Mutex()
    private var initialized=false
    private val _active=MutableStateFlow<ActiveFont?>(null)
    val active=_active.asStateFlow()
    private fun root(c:Context)=File(c.noBackupFilesDir,"google-fonts")
    private fun prefs(c:Context)=c.getSharedPreferences("app_font",Context.MODE_PRIVATE)

    private fun catalogCache(c:Context)=AtomicFile(File(c.noBackupFilesDir,"google-font-catalog.json"))
    private fun readCatalog(c:Context):FontCatalog {
        val cached=runCatching{
            val cache=catalogCache(c)
            require(cache.baseFile.length()<=1024*1024)
            decodeFontCatalog(cache.openRead().bufferedReader().use{it.readText()})
        }.getOrNull()
        return cached ?: decodeFontCatalog(c.assets.open("fonts/google-fonts-catalog.json").bufferedReader().use{it.readText()})
    }
    suspend fun catalog(c:Context):FontCatalog=withContext(Dispatchers.IO){readCatalog(c)}

    private fun currentRevision():String {
        // No GitHub API key or clone needed; read only the first ref advertisement packet.
        val connection=URL("https://github.com/google/fonts.git/info/refs?service=git-upload-pack")
            .openConnection() as HttpURLConnection
        connection.instanceFollowRedirects=false
        connection.connectTimeout=10000;connection.readTimeout=10000
        connection.setRequestProperty("Git-Protocol","version=0")
        connection.setRequestProperty("Accept","application/x-git-upload-pack-advertisement")
        try {
            require(connection.responseCode==200)
            require(connection.contentType?.startsWith("application/x-git-upload-pack-advertisement")==true)
            val prefix=connection.inputStream.use { input->
                val buffer=ByteArray(4096)
                var count=0
                while(count<buffer.size){
                    val n=input.read(buffer,count,buffer.size-count)
                    if(n<0)break
                    count+=n
                }
                String(buffer,0,count,Charsets.UTF_8)
            }
            return parseFontRepositoryHead(prefix)
        } finally {connection.disconnect()}
    }
    /** The website's public metadata endpoint is best-effort; retain offline catalog on failure. */
    suspend fun refreshCatalog(c:Context,force:Boolean=false):FontCatalog=withContext(Dispatchers.IO) {
        catalogLock.withLock {
            val previous=readCatalog(c)
            val now=System.currentTimeMillis()
            if(!force && fontCatalogFresh(previous,now))return@withLock previous
            val raw=fetch(URL("https://fonts.google.com/metadata/fonts"),8*1024*1024)
                ?.toString(Charsets.UTF_8) ?: error("Google Fonts catalog unavailable")
            val revision=currentRevision()
            val next=parseGoogleFontCatalog(raw,revision,now)
            // Never replace a usable catalog with a partial or unexpected response.
            require(next.names.size>=previous.names.size*8/10)
            coroutineContext.ensureActive()
            val json=JSONObject().put("revision",next.revision).put("families",JSONArray(next.names))
                .put("refreshedAt",next.refreshedAt)
            val cache=catalogCache(c);val output=cache.startWrite()
            try {
                output.write(json.toString().toByteArray(Charsets.UTF_8));cache.finishWrite(output)
            } catch(e:Exception){cache.failWrite(output);throw e}
            next
        }
    }
    private fun url(revision:String,dir:String,slug:String,file:String):URL {
        require(revision.matches(Regex("[a-f0-9]{40}")) && dir in setOf("ofl","apache","ufl"))
        require(slug.matches(Regex("[a-z0-9]{1,100}")))
        require(file in setOf("METADATA.pb","OFL.txt","LICENSE.txt","UFL.txt","LICENSE") || fontFilenameValid(file))
        return URL("https://raw.githubusercontent.com/google/fonts/$revision/$dir/$slug/"+URLEncoder.encode(file,"UTF-8").replace("+","%20"))
    }
    private fun fetch(url:URL,max:Int):ByteArray? {
        val connection=url.openConnection() as HttpURLConnection
        connection.instanceFollowRedirects=false
        connection.connectTimeout=10000;connection.readTimeout=15000
        try {
            if(connection.responseCode==404)return null
            require(connection.responseCode==200){"Font source unavailable"}
            require(connection.contentLengthLong<=max)
            return connection.inputStream.use{input->
                val out=ByteArrayOutputStream();val buf=ByteArray(8192)
                while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=max){"Font file too large"};out.write(buf,0,n)}
                out.toByteArray()
            }
        } finally {connection.disconnect()}
    }
    // This phase fetches ONLY metadata and license text, never a font binary.
    suspend fun review(c:Context,family:String,catalog:FontCatalog):FontReview=withContext(Dispatchers.IO) {
        val current=catalog(c)
        require(current.revision==catalog.revision && family in current.names)
        require(family in catalog.names)
        val slug=fontSlug(family)
        for(dir in listOf("ofl","apache","ufl")) {
            val metadata=fetch(url(catalog.revision,dir,slug,"METADATA.pb"),262144)?.toString(Charsets.UTF_8) ?: continue
            val candidates=when(dir){"ofl"->listOf("OFL.txt");"apache"->listOf("LICENSE.txt","LICENSE");else->listOf("UFL.txt","LICENSE.txt","LICENSE")}
            val license=candidates.firstNotNullOfOrNull { fetch(url(catalog.revision,dir,slug,it),131072) }
                ?.toString(Charsets.UTF_8) ?: error("License unavailable")
            return@withContext parseFontMetadata(family,catalog.revision,dir,metadata,license)
        }
        error("Font not available in this catalog revision")
    }
    private fun fileOkay(file:File):Boolean {
        if(!file.isFile || file.length() !in 12L..FILE_LIMIT.toLong())return false
        val magic=ByteArray(4);file.inputStream().use{require(it.read(magic)==4)}
        return magic.contentEquals(byteArrayOf(0,1,0,0)) || magic.contentEquals("OTTO".toByteArray(Charsets.US_ASCII))
    }
    private fun load(dir:File):ActiveFont {
        val j=JSONObject(File(dir,"manifest.json").readText())
        val license=File(dir,"LICENSE.txt").readText()
        require(license.isNotBlank() && fontHash(license.toByteArray(Charsets.UTF_8))==j.getString("licenseHash"))
        require(j.getBoolean("accepted"))
        val a=j.getJSONArray("faces")
        require(a.length() in 1..4)
        val fonts=mutableListOf<Font>()
        for(i in 0 until a.length()){
            val face=a.getJSONObject(i);val filename=face.getString("file")
            require(filename.matches(Regex("face-[0-3]\\.(ttf|otf)")))
            val file=File(dir,filename)
            require(fileOkay(file))
            require(fontHash(file.readBytes())==face.getString("hash"))
            Typeface.createFromFile(file)
            if(j.has("axisMin") && j.has("axisMax")) {
                val min=j.getInt("axisMin");val max=j.getInt("axisMax")
                require(min in 1..1000 && max in min..1000)
                for(weight in 100..900 step 100)fonts.add(Font(file,FontWeight(weight),
                    variationSettings=FontVariation.Settings(FontVariation.weight(weight.coerceIn(min,max)))))
            } else fonts.add(Font(file,FontWeight(face.getInt("weight"))))
        }
        return ActiveFont(j.getString("name"),FontFamily(fonts),license,j.getString("license"))
    }
    private fun initializeLocked(c:Context) {
        if(initialized)return
        initialized=true
        val key=prefs(c).getString("active",null)?.takeIf{it.matches(Regex("[a-f0-9]{64}"))}
        _active.value=key?.let{runCatching{load(File(root(c),it))}.getOrNull()}
        if(_active.value==null)prefs(c).edit().remove("active").commit()
        // Inactive files may still be referenced by Compose until process restart.
        root(c).listFiles()?.filter{it.name!=key || _active.value==null}?.forEach{it.deleteRecursively()}
    }
    suspend fun initialize(c:Context)=withContext(Dispatchers.IO){lock.withLock{initializeLocked(c)}}

    // A reviewed license is an explicit prerequisite. No implicit acceptance or fallback download.
    suspend fun acceptAndInstall(c:Context,review:FontReview,acceptedHash:String):Unit=withContext(Dispatchers.IO) {
        lock.withLock {
            initializeLocked(c)
            val catalog=catalog(c)
            validateFontConsent(review,acceptedHash,catalog.revision)
            require(review.family in catalog.names)
            require(review.faces.size in 1..4 && review.faces.all{fontFilenameValid(it.filename) && it.weight in 1..1000})
            coroutineContext.ensureActive()
            val base=root(c).apply{mkdirs()}
            val key=fontHash((review.revision+"|"+review.family+"|"+acceptedHash).toByteArray(Charsets.UTF_8))
            val target=File(base,key)
            val cached=if(target.isDirectory)runCatching{load(target)}.getOrNull() else null
            if(cached!=null) {
                check(prefs(c).edit().putString("active",key).commit())
                _active.value=cached
                return@withLock
            }
            if(target.exists())target.deleteRecursively()
            val temp=File(base,"staging-"+java.util.UUID.randomUUID()).apply{mkdirs()}
            try {
                val files=JSONArray()
                var used=base.walkTopDown().filter{it.isFile}.sumOf{it.length()}
                for((i,face) in review.faces.withIndex()){
                    coroutineContext.ensureActive()
                    val bytes=fetch(url(review.revision,review.directory,fontSlug(review.family),face.filename),FILE_LIMIT)
                        ?: error("Font file unavailable")
                    used+=bytes.size
                    require(used<=TOTAL_LIMIT){"Font storage limit reached"}
                    val name="face-$i."+face.filename.substringAfterLast('.')
                    val file=File(temp,name);file.writeBytes(bytes)
                    require(fileOkay(file)){"Invalid font file"}
                    files.put(JSONObject().put("file",name).put("weight",face.weight).put("hash",fontHash(bytes)))
                }
                File(temp,"LICENSE.txt").writeText(review.licenseText)
                val manifest=JSONObject().put("name",review.family).put("revision",review.revision)
                    .put("license",review.licenseName).put("licenseHash",acceptedHash)
                    .put("accepted",true).put("acceptedAt",System.currentTimeMillis()).put("faces",files)
                review.variableWeights?.let{manifest.put("axisMin",it.first).put("axisMax",it.last)}
                File(temp,"manifest.json").writeText(manifest.toString())
                load(temp) // Validate before committing the new preference.
                coroutineContext.ensureActive()
                check(temp.renameTo(target))
                val installed=load(target)
                check(prefs(c).edit().putString("active",key).commit())
                _active.value=installed
            } finally {temp.deleteRecursively()}
        }
    }
    suspend fun reset(c:Context)=withContext(Dispatchers.IO){lock.withLock{
        initializeLocked(c)
        check(prefs(c).edit().remove("active").commit())
        _active.value=null
    }}
}
