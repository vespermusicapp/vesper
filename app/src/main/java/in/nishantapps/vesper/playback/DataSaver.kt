package `in`.nishantapps.vesper.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.metrolist.innertubex.extraction.AudioQuality
import `in`.nishantapps.vesper.data.downloads.DownloadTrigger
import `in`.nishantapps.vesper.data.downloads.DownloadTask

internal const val DATA_SAVER_KEY="data_saver"
internal const val DATA_SAVER_LOW_KEY="data_saver_low_quality"

internal data class DataSaverPolicy(val enabled:Boolean=false,val lowerQuality:Boolean=true) {
    fun active(metered:Boolean)=enabled && metered
    fun quality(normal:AudioQuality,metered:Boolean,explicit:AudioQuality?=null):AudioQuality =
        explicit ?: if(active(metered) && lowerQuality)AudioQuality.LOW else normal
    fun automaticLossless(metered:Boolean)=!active(metered)
    fun holdDownload(trigger:DownloadTrigger,networkRequired:Boolean,metered:Boolean,wifiOnly:Boolean):Boolean =
        networkRequired && metered && (wifiOnly || (enabled && (trigger==DownloadTrigger.LIKED || trigger==DownloadTrigger.SMART)))
    companion object {
        fun read(context:Context):DataSaverPolicy {
            val prefs=bufferingPreferences(context)
            return DataSaverPolicy(prefs.getBoolean(DATA_SAVER_KEY,false),prefs.getBoolean(DATA_SAVER_LOW_KEY,true))
        }
    }
}
/** Unknown routes are treated conservatively. Never read SSIDs or run probes. */
internal fun meteredConnection(context:Context):Boolean=runCatching {
    val manager=context.getSystemService(ConnectivityManager::class.java)
    val network=manager.activeNetwork
    val caps=manager.getNetworkCapabilities(network)
    caps==null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}.getOrDefault(true)
internal fun dataSaverActive(context:Context)=DataSaverPolicy.read(context).active(meteredConnection(context))
internal fun DownloadTask.requiresNetwork()= !uri.startsWith("content://") && !uri.startsWith("file://")
internal fun dataSaverHoldTask(task:DownloadTask,policy:DataSaverPolicy,metered:Boolean,wifiOnly:Boolean):Boolean =
    policy.holdDownload(task.trigger,task.requiresNetwork(),metered,wifiOnly)


/** Re-evaluate policy holds without overriding manual pauses or failed tasks. */
internal fun reconcileDownloadHolds(tasks:List<DownloadTask>,policy:DataSaverPolicy,
                                    metered:Boolean,wifiOnly:Boolean):List<DownloadTask> =
    tasks.map { task ->
        val hold=task.error==null && !task.paused && dataSaverHoldTask(task,policy,metered,wifiOnly)
        if(task.wifiHold==hold)task else task.copy(wifiHold=hold)
    }
