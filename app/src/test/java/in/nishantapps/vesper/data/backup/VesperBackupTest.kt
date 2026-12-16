package `in`.nishantapps.vesper.data.backup

import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.playlists.*
import `in`.nishantapps.vesper.data.downloads.DownloadQuality
import `in`.nishantapps.vesper.playback.audio.*
import `in`.nishantapps.vesper.playback.history.*
import `in`.nishantapps.vesper.ui.player.PlayerLayout
import `in`.nishantapps.vesper.ui.navigation.MiniPlayerStyle
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneOffset
import java.io.ByteArrayInputStream

class VesperBackupTest {
    private val now=1_800_000_000_000L
    private val remote=BackupTrack("yt-track-abcdefghijk","Fixture","Artist",120)
    private val localId="local-00000000-0000-0000-0000-000000000001"
    private val local=BackupTrack(localId,"Local fixture","Artist",180)
    private val playlist=BackupPlaylist("vesper-playlist-00000000-0000-0000-0000-000000000001","Test","Description",listOf(remote,local))
    private val settings=BackupSettings(PlayerLayout.IMMERSIVE,MiniPlayerStyle.ARTWORK,false,true,1.25f,1f,
        AudioPreferences(quality=QualityPreference.LOW,crossfadeSeconds=4),true,true,true,false,DownloadQuality.HIGH)
    private val backup=VesperBackup(now,settings,listOf(playlist),listOf(remote,local),listOf(BackupHistory(remote,now)))
    private fun localRecord(id:String=localId)=Record(id,"Local fixture","Artist",Source.LOCAL,"Song",
        tracks=listOf(Track("Local fixture",180,"content://fixture/private/path",id,artist="Artist")))
    @Test fun portableRoundTripPreservesSupportedFields() {
        val encoded=VesperBackupCodec.encode(backup)
        assertEquals(backup,VesperBackupCodec.decode(encoded))
        assertFalse(encoded.contains("content://"))
        assertFalse(encoded.contains("linkedScope"))
        assertFalse(encoded.contains("session"))
        assertFalse(encoded.contains("cookie"))
    }
    @Test fun selectedSectionsOnly() {
        val raw=VesperBackupCodec.encode(backup,BackupSelection(settings=false,playlists=true,likes=false,history=false))
        val result=VesperBackupCodec.decode(raw)
        assertNull(result.settings)
        assertEquals(listOf(playlist),result.playlists)
        assertTrue(result.likes.isEmpty())
        assertTrue(result.history.isEmpty())
    }
    @Test fun mergeIsIdempotentAndDoesNotOverwriteExistingPlaylist() {
        val first=mergeBackup(backup,BackupSelection(),listOf(localRecord()),emptyList(),emptySet(),emptyList(),ZoneOffset.UTC)
        assertEquals(1,first.addedPlaylists)
        assertEquals(2,first.addedLikes)
        assertEquals(1,first.addedHistory)
        assertEquals(2,first.playlists.single().tracks.size)
        val old=first.playlists.single().copy(title="Edited after export",linkedPlaylist="PL_example",linkedScope="true:1")
        val second=mergeBackup(backup,BackupSelection(),listOf(localRecord()),listOf(old),first.likes.map{it.id}.toSet(),first.history,ZoneOffset.UTC)
        assertEquals(listOf(old),second.playlists)
        assertEquals(0,second.addedLikes)
        assertEquals(0,second.addedHistory)
        assertEquals(first.history,second.history)
    }
    @Test fun localMatchesOnlyUniqueReceivingLibraryEntry() {
        val result=mergeBackup(backup,BackupSelection(),emptyList(),emptyList(),emptySet(),emptyList())
        assertEquals(2,result.skippedLocal)
        assertEquals(listOf(remote.id),result.playlists.single().tracks.map{it.id})
        val other=localRecord("local-00000000-0000-0000-0000-000000000002")
        assertEquals(other.tracks.single().uri,local.resolve(listOf(other))?.uri)
        assertNull(local.resolve(listOf(other,localRecord("local-00000000-0000-0000-0000-000000000003"))))
    }
    @Test fun rejectsUnsupportedOrMalformedBackupsBeforeRestore() {
        val raw=VesperBackupCodec.encode(backup)
        val invalid=JSONObject(raw).put("version",2).toString()
        assertTrue(runCatching{VesperBackupCodec.decode(invalid)}.isFailure)
        val invalidSettings=JSONObject(raw).apply{getJSONObject("settings").put("speed",1000)}.toString()
        assertTrue(runCatching{VesperBackupCodec.decode(invalidSettings)}.isFailure)
        val invalidId=JSONObject(raw).apply{getJSONArray("likes").getJSONObject(0).put("id","file:///private")}.toString()
        assertTrue(runCatching{VesperBackupCodec.decode(invalidId)}.isFailure)
        assertTrue(runCatching{VesperBackupCodec.decode(raw+"{}")}.isFailure)
        assertTrue(runCatching{VesperBackupCodec.decode("[".repeat(30)+"]".repeat(30))}.isFailure)
        assertTrue(runCatching{VesperBackupCodec.readBounded(ByteArrayInputStream(ByteArray(BACKUP_MAX_BYTES+1)))}.isFailure)
    }
    @Test fun unknownCredentialAndPathFieldsAreNeverImported() {
        val doc=JSONObject(VesperBackupCodec.encode(backup)).put("cookie","fixture-secret")
        doc.getJSONArray("playlists").getJSONObject(0).put("linkedScope","true:123")
            .getJSONArray("tracks").getJSONObject(0).put("uri","file:///private/fixture")
        val decoded=VesperBackupCodec.decode(doc.toString())
        val serialized=VesperBackupCodec.encode(decoded)
        assertFalse(serialized.contains("fixture-secret"))
        assertFalse(serialized.contains("linkedScope"))
        assertFalse(serialized.contains("file:///private"))
        assertEquals(backup,decoded)
    }
    @Test fun fullHistoryDoesNotDiscardExistingEntries() {
        val r=remote.record(emptyList())!!
        val history=(0 until HISTORY_LIMIT).map{ListeningEntry(r.copy(id="fixture-$it"),now-it*86400000L)}
        val merged=mergeBackup(backup,BackupSelection(settings=false,playlists=false,likes=false,history=true),
            emptyList(),emptyList(),emptySet(),history,ZoneOffset.UTC)
        assertEquals(history,merged.history)
        assertEquals(0,merged.addedHistory)
    }
}
