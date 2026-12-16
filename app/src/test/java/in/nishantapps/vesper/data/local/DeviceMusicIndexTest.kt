package `in`.nishantapps.vesper.data.local

import org.junit.Assert.*
import org.junit.Test

class DeviceMusicIndexTest {
    private fun row(id:Int,title:String="Track",artist:String="Artist",volume:String="external_primary",added:Long=100)=
        DeviceAudioRow("content://media/$volume/audio/media/$id",title,artist,120,added)
    @Test fun usesAudioPermissionOnModernAndroidAndLegacyReadOnlyOnOlderVersions(){
        assertEquals("android.permission.READ_EXTERNAL_STORAGE",deviceMusicPermission(26))
        assertEquals("android.permission.READ_EXTERNAL_STORAGE",deviceMusicPermission(32))
        assertEquals("android.permission.READ_MEDIA_AUDIO",deviceMusicPermission(33))
        assertEquals("android.permission.READ_MEDIA_AUDIO",deviceMusicPermission(37))
    }
    @Test fun stableIdsAreIndependentOfTitlesAndDistinguishVolumeAndNewRows(){
        val a=row(7)
        assertEquals(a.id,a.copy(title="Renamed",artist="Other").id)
        assertTrue(a.id.matches(Regex("local-[a-f0-9-]{36}")))
        assertNotEquals(a.id,row(7,volume="sdcard").id)
        assertNotEquals(a.id,row(7,added=200).id)
    }
    @Test fun duplicatesUseExactCanonicalUriNotNames(){
        val a=row(1)
        val b=row(2)
        val c=row(1,volume="other")
        val merged=mergeDeviceMusic(listOf(a,a.copy(title="Changed"),b,c),setOf(a.uri))
        assertEquals(setOf(b.id,c.id),merged.map{it.id}.toSet())
        assertEquals(3,mergeDeviceMusic(listOf(a,a,b,c),emptySet()).size)
    }
    @Test fun refreshReplacesOnlyDiscoveredRows(){
        val a=row(1,"Zulu")
        val b=row(2,"alpha")
        val c=row(3,"Beta")
        val initial=mergeDeviceMusic(listOf(a,b),emptySet())
        assertEquals(listOf(b.id,a.id),initial.map{it.id})
        val refreshed=mergeDeviceMusic(listOf(a.copy(title="Updated"),c),emptySet())
        assertEquals(listOf(c.id,a.id),refreshed.map{it.id})
        assertFalse(refreshed.any{it.id==b.id})
        assertEquals("Updated",refreshed.last().title)
        assertTrue(mergeDeviceMusic(emptyList(),emptySet()).isEmpty())
    }
}
