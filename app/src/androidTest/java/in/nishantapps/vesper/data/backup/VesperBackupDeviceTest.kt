package `in`.nishantapps.vesper.data.backup

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.playback.playbackScope
import `in`.nishantapps.vesper.ui.player.PlayerLayout
import `in`.nishantapps.vesper.playback.audio.QualityPreference
import org.junit.Test
import org.junit.Assert.*

class VesperBackupDeviceTest {
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private val app get()=instrument.targetContext.applicationContext as Application
    @Test fun restorePersistsAcrossModelRecreationAndIsIdempotent() {
        assertTrue(app.packageName.endsWith(".cachecheck"))
        instrument.runOnMainSync {
            val store=ViewModelStore()
            var nextStore:ViewModelStore?=null
            try {
                fun model(s:ViewModelStore)=ViewModelProvider(s,ViewModelProvider.AndroidViewModelFactory.getInstance(app))[RoomModel::class.java]
                val m=model(store)
                val original=m.backupSnapshot()
                val song=BackupTrack("yt-track-abcdefghijk","Generated fixture","Test",120)
                val playlist=BackupPlaylist("vesper-playlist-00000000-0000-0000-0000-000000000099","Backup fixture","",listOf(song))
                val prefs=original.settings!!.copy(player=PlayerLayout.IMMERSIVE,
                    audio=original.settings.audio.copy(quality=QualityPreference.LOW),dataSaver=true)
                val fixture=VesperBackup(System.currentTimeMillis(),prefs,listOf(playlist),listOf(song),
                    listOf(BackupHistory(song,System.currentTimeMillis())))
                val decoded=VesperBackupCodec.decode(VesperBackupCodec.encode(fixture))
                val scope=playbackScope(app)
                val restored=m.restoreBackup(decoded,BackupSelection(),scope)
                assertEquals(1,restored.addedPlaylists)
                assertEquals(1,restored.addedLikes)
                assertEquals(1,restored.addedHistory)
                val again=m.restoreBackup(decoded,BackupSelection(),scope)
                assertEquals(0,again.addedPlaylists)
                assertEquals(0,again.addedLikes)
                assertEquals(0,again.addedHistory)
                store.clear()
                val reopened=ViewModelStore()
                nextStore=reopened
                val persisted=model(reopened).backupSnapshot()
                assertEquals(prefs,persisted.settings)
                assertTrue(persisted.playlists.any{it==playlist})
                assertTrue(persisted.likes.any{it.id==song.id})
                assertTrue(persisted.history.any{it.track.id==song.id})
                assertTrue(runCatching{model(reopened).restoreBackup(decoded,BackupSelection(),"invalid-scope")}.isFailure)
            }finally{store.clear();nextStore?.clear()}
        }
    }
}
