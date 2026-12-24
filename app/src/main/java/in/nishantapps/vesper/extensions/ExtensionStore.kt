package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.core.model.FeatureFlags
import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** User-installed declarative extensions only. No network, reflection, JS engine or Android bridge. */
internal object ExtensionStore {
    private val mutex=Mutex()
    private var loaded=false
    private val _items=MutableStateFlow<List<InstalledExtension>>(emptyList())
    val items=_items.asStateFlow()
    private fun file(context:Context)=AtomicFile(File(context.noBackupFilesDir,"ui_extensions.json"))
    suspend fun initialize(context:Context)=withContext(Dispatchers.IO) {
        if (!FeatureFlags.EXTENSIONS) return@withContext
        mutex.withLock{load(context)}
    }
    private fun load(context:Context) {
        if(loaded)return
        val f=file(context)
        _items.value=if(f.baseFile.exists())runCatching{
            f.openRead().use{input->
                val max=MAX_EXTENSIONS*(MAX_EXTENSION_BYTES*2+100)
                ExtensionCodec.decode(readBounded(input,max))
            }
        }.getOrDefault(emptyList()) else emptyList()
        loaded=true
    }
    private fun readBounded(input:java.io.InputStream,limit:Int):String {
        val bytes=ByteArrayOutputStream()
        val buffer=ByteArray(4096)
        while(true) {
            val n=input.read(buffer)
            if(n<0)break
            if(bytes.size()+n>limit)throw IllegalArgumentException("Extension file is too large.")
            bytes.write(buffer,0,n)
        }
        return bytes.toByteArray().toString(Charsets.UTF_8)
    }
    suspend fun preview(context:Context,uri:Uri):InstalledExtension=withContext(Dispatchers.IO) {
        requireExtensionsEnabled()
        require(uri.scheme=="content"){"Choose an extension file from Android's document picker."}
        val source=context.contentResolver.openInputStream(uri)?.use{readBounded(it,MAX_EXTENSION_BYTES)}
            ?:throw IllegalArgumentException("Couldn't read the extension file.")
        InstalledExtension(ExtensionCodec.parse(source),source)
    }
    suspend fun previewExample(context:Context):InstalledExtension=withContext(Dispatchers.IO) {
        requireExtensionsEnabled()
        val source=context.assets.open("extensions/quick-links.js").use{readBounded(it,MAX_EXTENSION_BYTES)}
        InstalledExtension(ExtensionCodec.parse(source),source)
    }
    private suspend fun change(context:Context,transform:(List<InstalledExtension>)->List<InstalledExtension>)=withContext(Dispatchers.IO) {
        requireExtensionsEnabled()
        mutex.withLock {
            load(context)
            val next=transform(_items.value)
            if(next==_items.value)return@withLock
            require(next.size<=MAX_EXTENSIONS){"Maximum of eight installed extensions."}
            val atomic=file(context)
            val out=atomic.startWrite()
            try {out.write(ExtensionCodec.encode(next).toByteArray(Charsets.UTF_8));atomic.finishWrite(out)}
            catch(e:Exception){atomic.failWrite(out);throw e}
            _items.value=next
        }
    }
    suspend fun install(context:Context,item:InstalledExtension)=change(context){current->
        require(current.none{it.spec.id==item.spec.id}){"Remove the existing version before installing this extension."}
        current+item.copy(enabled=false)
    }
    suspend fun setEnabled(context:Context,id:String,enabled:Boolean)=change(context){list->
        list.map{if(it.spec.id==id)it.copy(enabled=enabled) else it}
    }
    suspend fun remove(context:Context,id:String)=change(context){list->list.filterNot{it.spec.id==id}}
    suspend fun move(context:Context,id:String,delta:Int)=change(context){list->
        val index=list.indexOfFirst{it.spec.id==id}
        val target=index+delta
        if(index<0 || target !in list.indices)list else list.toMutableList().apply {add(target,removeAt(index))}
    }
    suspend fun disableAll(context:Context)=change(context){list->list.map{it.copy(enabled=false)}}
}
