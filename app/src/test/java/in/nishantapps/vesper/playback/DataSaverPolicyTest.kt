package `in`.nishantapps.vesper.playback

import com.metrolist.innertubex.extraction.AudioQuality
import `in`.nishantapps.vesper.data.downloads.*
import org.junit.Assert.*
import org.junit.Test

class DataSaverPolicyTest {
    private val saver=DataSaverPolicy(enabled=true)
    private fun task(trigger:DownloadTrigger,uri:String="yt-track-abcdefghijk",paused:Boolean=false,error:String?=null,
                     held:Boolean=false)=DownloadTask(trigger.name,"Test","",uri,null,null,DownloadQuality.HIGH,
        if(uri.startsWith("yt-track-"))"scope" else null,error=error,trigger=trigger,
        paused=paused,wifiHold=held,bytesDone=123L,validator="fixture")
    @Test fun defaultIsOffAndUnmeteredIsUnaffected() {
        assertFalse(DataSaverPolicy().active(true))
        assertFalse(saver.active(false))
        assertEquals(AudioQuality.HIGH,DataSaverPolicy().quality(AudioQuality.HIGH,true))
        assertEquals(AudioQuality.HIGH,saver.quality(AudioQuality.HIGH,false))
        assertTrue(saver.automaticLossless(false))
    }
    @Test fun lowQualityIsOptionalAndManualSelectionWins() {
        assertEquals(AudioQuality.LOW,saver.quality(AudioQuality.HIGH,true))
        assertEquals(AudioQuality.HIGH,saver.copy(lowerQuality=false).quality(AudioQuality.HIGH,true))
        assertEquals(AudioQuality.HIGH,saver.quality(AudioQuality.LOW,true,AudioQuality.HIGH))
        assertEquals(AudioQuality.MP4,saver.quality(AudioQuality.HIGH,true,AudioQuality.MP4))
        assertFalse(saver.automaticLossless(true))
        assertFalse(saver.copy(lowerQuality=false).automaticLossless(true))
    }
    @Test fun onlyAutomaticNetworkDownloadsAreHeldWithSaver() {
        DownloadTrigger.entries.forEach{trigger->
            val held=trigger==DownloadTrigger.LIKED || trigger==DownloadTrigger.SMART
            assertEquals(held,dataSaverHoldTask(task(trigger),saver,true,false))
            assertFalse(dataSaverHoldTask(task(trigger),saver,false,false))
            assertFalse(dataSaverHoldTask(task(trigger),DataSaverPolicy(),true,false))
        }
    }
    @Test fun wifiOnlyTakesPrecedenceAndLocalCopiesDoNotNeedNetwork() {
        assertTrue(dataSaverHoldTask(task(DownloadTrigger.MANUAL),saver,true,true))
        assertTrue(dataSaverHoldTask(task(DownloadTrigger.LINK,"https://example.invalid/audio"),DataSaverPolicy(),true,true))
        assertFalse(dataSaverHoldTask(task(DownloadTrigger.IMPORT,"content://local/audio"),saver,true,true))
        assertFalse(dataSaverHoldTask(task(DownloadTrigger.IMPORT,"file:///local/audio"),saver,true,true))
    }
    @Test fun holdsReleaseOnUnmeteredWithoutResettingPartialOrManualPause() {
        val a=task(DownloadTrigger.LIKED)
        val b=task(DownloadTrigger.SMART,paused=true)
        val c=task(DownloadTrigger.MANUAL,error="previous failure")
        val d=task(DownloadTrigger.ALBUM)
        val original=listOf(a,b,c,d)
        val held=reconcileDownloadHolds(original,saver,true,false)
        assertEquals(listOf(a.copy(wifiHold=true),b,c,d),held)
        assertEquals(original,reconcileDownloadHolds(held,saver,false,false))
        assertEquals(original,reconcileDownloadHolds(held,DataSaverPolicy(),true,false))
        assertEquals(123L,held.first().bytesDone)
        assertEquals("fixture",held.first().validator)
        val wifiOnly=reconcileDownloadHolds(original,saver,true,true)
        assertTrue(wifiOnly.last().wifiHold)
        assertFalse(wifiOnly[1].ready)
        assertFalse(wifiOnly[2].ready)
    }
}
