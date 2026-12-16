package `in`.nishantapps.vesper.data.local

import android.app.Application
import android.database.MatrixCursor
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import `in`.nishantapps.vesper.core.state.RoomModel
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DeviceMusicIndexDeviceTest {
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private val app get()=instrument.targetContext.applicationContext as Application
    @Before fun verifyIsolated() {
        check(app.packageName.endsWith(".cachecheck"))
        // Do not query the user's real shared media during this suite.
        check(!hasDeviceMusicPermission(app))
    }
    @Test fun realAndroidCursorMapsMusicRowsAndIgnoresInvalidDuration() {
        val columns=arrayOf("_id","title","artist","_display_name","duration","date_added")
        val base=Uri.parse("content://media/external_primary/audio/media")
        MatrixCursor(columns).use { c->
            c.addRow(arrayOf<Any>(1L,"  Title  ","Artist","a.wav",121000L,1000L))
            c.addRow(arrayOf<Any>(2L,"<unknown>","<unknown>","Original fixture.wav",500L,2000L))
            c.addRow(arrayOf<Any>(3L,"Invalid","Artist","b.wav",0L,3000L))
            assertTrue(c.moveToNext())
            val first=deviceAudioRow(c,base)!!
            assertEquals("content://media/external_primary/audio/media/1",first.uri)
            assertEquals("Title",first.title)
            assertEquals(121,first.seconds)
            assertTrue(c.moveToNext())
            val second=deviceAudioRow(c,base)!!
            assertEquals("Original fixture",second.title)
            assertEquals("Unknown artist",second.artist)
            assertEquals(1,second.seconds)
            assertTrue(c.moveToNext())
            assertNull(deviceAudioRow(c,base))
        }
    }
    @Test fun scannerCannotRunWithoutExplicitPermission()=runBlocking {
        assertTrue(runCatching{DeviceMusicIndex(app).scan()}.isFailure)
    }
    @Test fun enablingAndDisablingWithoutPermissionPreservesStoredLibrary() {
        instrument.runOnMainSync {
            val prefs=app.getSharedPreferences("record_room",0)
            val previous=prefs.getString("local",null)
            val previousFlag=prefs.getBoolean(DEVICE_INDEX_KEY,false)
            val id="local-00000000-0000-0000-0000-000000000005"
            val fixture=JSONArray().put(JSONObject().put("id",id).put("title","Fixture")
                .put("artist","Fixture artist").put("art","").put("uri","content://fixture/audio")
                .put("seconds",60).put("colors",JSONArray(listOf(-1,-16777216)))).toString()
            val store=ViewModelStore()
            try {
                prefs.edit().putString("local",fixture).putBoolean(DEVICE_INDEX_KEY,false).commit()
                val m=ViewModelProvider(store,ViewModelProvider.AndroidViewModelFactory.getInstance(app))[RoomModel::class.java]
                assertFalse(m.deviceIndexEnabled)
                assertEquals(listOf(id),m.localRecords.map{it.id})
                m.setDeviceIndexEnabled(true)
                assertFalse(m.deviceIndexPermission)
                assertEquals(0,m.indexedMusicCount)
                assertEquals(listOf(id),m.localRecords.map{it.id})
                m.setDeviceIndexEnabled(false)
                assertEquals(fixture,prefs.getString("local",null))
                assertEquals(listOf(id),m.localRecords.map{it.id})
            }finally {
                store.clear()
                val edit=prefs.edit().putBoolean(DEVICE_INDEX_KEY,previousFlag)
                if(previous==null)edit.remove("local") else edit.putString("local",previous)
                edit.commit()
            }
        }
    }
}
