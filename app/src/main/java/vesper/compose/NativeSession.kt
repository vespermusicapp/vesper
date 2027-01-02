package vesper.compose

import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.extensions.*
import `in`.nishantapps.vesper.ui.player.share.ClipShareTarget
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import `in`.nishantapps.vesper.core.diagnostics.*
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.data.account.*
import `in`.nishantapps.vesper.data.artwork.*
import `in`.nishantapps.vesper.data.catalog.*
import `in`.nishantapps.vesper.data.home.*
import `in`.nishantapps.vesper.data.downloads.*
import `in`.nishantapps.vesper.data.playlists.*
import `in`.nishantapps.vesper.data.backup.*
import `in`.nishantapps.vesper.data.local.*
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.audio.*
import `in`.nishantapps.vesper.playback.history.*
import `in`.nishantapps.vesper.playback.insights.*
import java.time.LocalDate
import `in`.nishantapps.vesper.playback.lyrics.*
import `in`.nishantapps.vesper.playback.video.*
import `in`.nishantapps.vesper.data.library.*
import `in`.nishantapps.vesper.ui.player.*
import `in`.nishantapps.vesper.ui.navigation.MiniPlayerStyle
import `in`.nishantapps.vesper.data.search.*
import `in`.nishantapps.vesper.ui.theme.*
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color

/** First-party Compose API. Keep this object stable across recompositions.
 * Reads observe the original snapshot state. Commands always go to the owning model.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class NativeSession(private val owner: RoomModel) {
    val youtubeAccountName get() = owner.youtubeAccountName
    val youtubeAccountInfo get() = owner.youtubeAccountInfo
    val youtubeAccountConnected get() = owner.youtubeAccountConnected
    val youtubeAccountSaved get() = owner.youtubeAccountSaved
    val youtubeAccountRevision get() = owner.youtubeAccountRevision
    val youtubeAccountBusy get() = owner.youtubeAccountBusy
    fun cancelYoutubeLogin() = owner.cancelYoutubeLogin()
    val remoteHome get() = owner.remoteHome
    val remoteHomeSections get() = owner.remoteHomeSections
    val remoteHomeLoading get() = owner.remoteHomeLoading
    val remoteHomeError get() = owner.remoteHomeError
    val homeContinuation get() = owner.homeContinuation
    val homeMoreLoading get() = owner.homeMoreLoading
    val remoteExplore get() = owner.remoteExplore
    val remoteLikedPlaylists get() = owner.remoteLikedPlaylists
    val remoteLikedPlaylistsLoading get() = owner.remoteLikedPlaylistsLoading
    val remoteLikedPlaylistsFailed get() = owner.remoteLikedPlaylistsFailed
    var libraryFilter get() = owner.libraryFilter
        set(value) { owner.libraryFilter = value }
    val libraryViews get() = owner.libraryViews
    fun updateLibraryLayout(target:LibraryLayoutTarget,layout:HomeLayout) = owner.updateLibraryLayout(target, layout)
    val remoteBrowse get() = owner.remoteBrowse
    val remoteBrowseTitle get() = owner.remoteBrowseTitle
    val remoteBrowseLoading get() = owner.remoteBrowseLoading
    val remoteBrowseError get() = owner.remoteBrowseError
    val songMenu get() = owner.songMenu
    val qualityDetails get() = owner.qualityDetails
    val qualityDetailsLoading get() = owner.qualityDetailsLoading
    val qualityDetailsError get() = owner.qualityDetailsError
    suspend fun prefetchAlbumQualities(record:Record) = owner.prefetchAlbumQualities(record)
    fun openQualityDetails(track:Track,profile:TrackQualityProfile,force:Boolean=false) = owner.openQualityDetails(track, profile, force)
    fun refreshQualityDetails() = owner.refreshQualityDetails()
    fun closeQualityDetails() = owner.closeQualityDetails()
    fun openSongMenu(record:Record, track:Track? = record.tracks.firstOrNull()) = owner.openSongMenu(record, track)
    suspend fun resolveSongDestinations(target:SongMenuTarget) = owner.resolveSongDestinations(target)
    fun closeSongMenu() = owner.closeSongMenu()
    fun keepLyricsOffline(trackId:String) = owner.keepLyricsOffline(trackId)
    fun removeOfflineLyrics(trackId:String) = owner.removeOfflineLyrics(trackId)
    fun playerLyricDocument(trackId:String) = owner.playerLyricDocument(trackId)
    fun wordLyricsLoadingFor(trackId:String) = owner.wordLyricsLoadingFor(trackId)
    fun lyricClock(trackId:String) = owner.lyricClock(trackId)
    fun lyricAudioDuration() = owner.lyricAudioDuration()
    fun seekLyricTime(cueMs:Long) = owner.seekLyricTime(cueMs)
    fun loadWordLyrics(force:Boolean=false) = owner.loadWordLyrics(force)
    fun cancelWordLyricsLookup() = owner.cancelWordLyricsLookup()
    val remoteRelatedRecords get() = owner.remoteRelatedRecords
    val remoteSearch get() = owner.remoteSearch
    val remoteSearchLoading get() = owner.remoteSearchLoading
    val remoteSearchError get() = owner.remoteSearchError
    val searchContinuation get() = owner.searchContinuation
    val searchSuggestions get() = owner.searchSuggestions
    val suggestionQuery get() = owner.suggestionQuery
    val homeSnapshotReady get() = owner.homeSnapshotReady
    fun markStartupHomeDrawn() = owner.markStartupHomeDrawn()
    val recentSearches get() = owner.recentSearches
    fun rememberSearch(input:String) = owner.rememberSearch(input)
    fun removeRecentSearch(value:String) = owner.removeRecentSearch(value)
    fun clearRecentSearches() = owner.clearRecentSearches()
    val searchInput get() = owner.searchInput
    val submittedSearch get() = owner.submittedSearch
    fun editSearch(input:String) = owner.editSearch(input)
    fun submitSearch(input:String) = owner.submitSearch(input)
    var searchTab get() = owner.searchTab
        set(value) { owner.searchTab = value }
    val playlistSearchFilter get() = owner.playlistSearchFilter
    val displayedSearchQuery get() = owner.displayedSearchQuery
    val displayedSearchKind get() = owner.displayedSearchKind
    val displayedSearchFilter get() = owner.displayedSearchFilter
    val includesYouTube get() = owner.includesYouTube
    fun selectPlaylistSearchFilter(index: Int) = owner.selectPlaylistSearchFilter(index)
    suspend fun loadRemoteHome(force: Boolean = false) = owner.loadRemoteHome(force)
    fun loadMoreHome() = owner.loadMoreHome()
    suspend fun loadRemoteExplore(force: Boolean = false) = owner.loadRemoteExplore(force)
    fun openBrowse(endpoint: YouTubeEndpoint, title: String) = owner.openBrowse(endpoint, title)
    fun loadMoreBrowse() = owner.loadMoreBrowse()
    suspend fun loadLikedPlaylists() = owner.loadLikedPlaylists()
    fun syncedLoadingFor(trackId:String) = owner.syncedLoadingFor(trackId)
    fun loadSyncedLyrics(force:Boolean=false) = owner.loadSyncedLyrics(force)
    fun lyricsLoadingFor(trackId: String) = owner.lyricsLoadingFor(trackId)
    fun captionsLoadingFor(trackId: String) = owner.captionsLoadingFor(trackId)
    fun loadRemotePlaybackContext(force: Boolean = false) = owner.loadRemotePlaybackContext(force)
    suspend fun searchQueueSongs(query:String,online:Boolean) = owner.searchQueueSongs(query, online)
    fun enqueueCollection(record:Record,next:Boolean) = owner.enqueueCollection(record, next)
    fun enqueueSong(target:SongMenuTarget,next:Boolean) = owner.enqueueSong(target, next)
    fun loadTranscript(force: Boolean = false) = owner.loadTranscript(force)
    fun playRemoteEndpoint(endpoint: YouTubeWatchEndpoint,playlist:Record?=null) = owner.playRemoteEndpoint(endpoint, playlist)
    suspend fun loadSearchSuggestions(input: String) = owner.loadSearchSuggestions(input)
    suspend fun loadRemoteSearch(
        query: String, kind: YouTubeKind?, force: Boolean = false, filter: YouTubeSearchFilter? = null
    ) = owner.loadRemoteSearch(query, kind, force, filter)
    fun loadMoreRemote() = owner.loadMoreRemote()
    val localRecords get() = owner.localRecords
    val deviceIndexEnabled get() = owner.deviceIndexEnabled
    val deviceIndexPermission get() = owner.deviceIndexPermission
    val deviceIndexBusy get() = owner.deviceIndexBusy
    val nativePlaylists get() = owner.nativePlaylists
    val nativePlaylistRecords get() = owner.nativePlaylistRecords
    fun saveMix(record:Record) = owner.saveMix(record)
    fun createPlaylist(title:String,description:String="",song:SongMenuTarget?=null) = owner.createPlaylist(title, description, song)
    fun renamePlaylist(id:String,title:String,description:String) = owner.renamePlaylist(id, title, description)
    fun addPlaylistSong(id:String,target:SongMenuTarget) = owner.addPlaylistSong(id, target)
    fun removePlaylistSong(id:String,trackId:String) = owner.removePlaylistSong(id, trackId)
    fun movePlaylistSong(id:String,from:Int,to:Int) = owner.movePlaylistSong(id, from, to)
    fun deletePlaylist(id:String) = owner.deletePlaylist(id)
    val playlistSyncBusy get() = owner.playlistSyncBusy
    val playlistTransferBusy get() = owner.playlistTransferBusy
    fun canRefreshPlaylist(id:String) = owner.canRefreshPlaylist(id)
    fun syncYoutubePlaylist(record:Record) = owner.syncYoutubePlaylist(record)
    fun refreshLinkedPlaylist(id:String) = owner.refreshLinkedPlaylist(id)
    fun importPlaylistFile(uri:Uri) = owner.importPlaylistFile(uri)
    fun exportPlaylistFile(id:String,uri:Uri,m3u:Boolean=false) = owner.exportPlaylistFile(id, uri, m3u)
    val records get() = owner.records
    val liked get() = owner.liked
    val source get() = owner.source
    val homePreferences get() = owner.homePreferences
    fun updateHomePreferences(value:HomePreferences) = owner.updateHomePreferences(value)
    val speedDialPins get() = owner.speedDialPins
    fun isPinned(record:Record) = owner.isPinned(record)
    fun toggleSpeedDial(record:Record) = owner.toggleSpeedDial(record)
    fun moveSpeedDial(id:String,to:String) = owner.moveSpeedDial(id, to)
    fun unpinSpeedDial(id:String) = owner.unpinSpeedDial(id)
    fun pruneUnavailableSpeedDial() = owner.pruneUnavailableSpeedDial()
    val dailyMixLoading get() = owner.dailyMixLoading
    fun personalMixCatalog() = owner.personalMixCatalog()
    suspend fun refreshDailyMixes(force:Boolean=false) = owner.refreshDailyMixes(force)
    fun moodsFor(song:Record) = owner.moodsFor(song)
    fun toggleMood(song:Record,mood:SessionMood) = owner.toggleMood(song, mood)
    suspend fun createMoodSession(mood:SessionMood,minutes:Int,includeProvider:Boolean) = owner.createMoodSession(mood, minutes, includeProvider)
    val playerLayout get() = owner.playerLayout
    fun updatePlayerLayout(value:PlayerLayout) = owner.updatePlayerLayout(value)
    val miniPlayerStyle get() = owner.miniPlayerStyle
    fun updateMiniPlayerStyle(value:MiniPlayerStyle) = owner.updateMiniPlayerStyle(value)
    val playerGestures get() = owner.playerGestures
    fun updatePlayerGesture(gesture:PlayerGesture,enabled:Boolean) = owner.updatePlayerGesture(gesture, enabled)
    val lyricsAppearance get() = owner.lyricsAppearance
    fun updateLyricsAppearance(value:LyricsAppearance) = owner.updateLyricsAppearance(value)
    val backgroundPreferences get() = owner.backgroundPreferences
    fun updateBackgroundPreferences(value:BackgroundPreferences) = owner.updateBackgroundPreferences(value)
    val motionBackground get() = owner.motionBackground
    fun updateMotionBackground(value:Boolean) = owner.updateMotionBackground(value)
    val hideIdleNavigation get() = owner.hideIdleNavigation
    fun updateHideIdleNavigation(value:Boolean) = owner.updateHideIdleNavigation(value)
    val screen get() = owner.screen
    val selected get() = owner.selected
    val listeningHistory get() = owner.listeningHistory
    fun removeListeningEntry(entry:ListeningEntry) = owner.removeListeningEntry(entry)
    fun openHistoryEntry(entry:ListeningEntry) = owner.openHistoryEntry(entry)
    fun playListeningHistory(entries:List<ListeningEntry>,shuffled:Boolean=false) = owner.playListeningHistory(entries, shuffled)
    fun openListeningHistory() = owner.openListeningHistory()
    fun clearListeningHistory() = owner.clearListeningHistory()
    val downloadedIds get() = owner.downloadedIds
    val downloadedSourceIds get() = owner.downloadedSourceIds
    val managedCopyRecords get() = owner.managedCopyRecords
    val appDownloadedIds get() = owner.appDownloadedIds
    val downloadedRecords get() = owner.downloadedRecords
    val deviceRecords get() = owner.deviceRecords
    val downloadTasks get() = owner.downloadTasks
    val downloadProgressById get() = owner.downloadProgressById
    val downloadStorage get() = owner.downloadStorage
    val damagedDownloads get() = owner.damagedDownloads
    val downloadProgress get() = owner.downloadProgress
    val downloadError get() = owner.downloadError
    val pendingDownloads get() = owner.pendingDownloads
    val failedDownloads get() = owner.failedDownloads
    val downloadActiveIds get() = owner.downloadActiveIds
    val downloadActiveCount get() = owner.downloadActiveCount
    val downloadQueuedCount get() = owner.downloadQueuedCount
    val downloadPausedCount get() = owner.downloadPausedCount
    val downloadFailedCount get() = owner.downloadFailedCount
    val downloadsPausedAll get() = owner.downloadsPausedAll
    val hasActiveDownloads get() = owner.hasActiveDownloads
    val downloadQuality get() = owner.downloadQuality
    val downloadWifiOnly get() = owner.downloadWifiOnly
    val autoDownloadLiked get() = owner.autoDownloadLiked
    val smartDownloadsEnabled get() = owner.smartDownloadsEnabled
    val smartDownloadLimit get() = owner.smartDownloadLimit
    fun setDownloadQuality(q:DownloadQuality) = owner.setDownloadQuality(q)
    fun setDownloadWifiOnly(value:Boolean) = owner.setDownloadWifiOnly(value)
    fun setAutoDownloadLiked(value:Boolean) = owner.setAutoDownloadLiked(value)
    fun setSmartDownloadsEnabled(value:Boolean) = owner.setSmartDownloadsEnabled(value)
    fun setSmartDownloadLimit(value:Int) = owner.setSmartDownloadLimit(value)
    fun pauseDownload(id:String) = owner.pauseDownload(id)
    fun resumeDownload(id:String) = owner.resumeDownload(id)
    fun cancelQueuedDownload(id:String) = owner.cancelQueuedDownload(id)
    fun retryFailedDownload(id:String) = owner.retryFailedDownload(id)
    fun pauseAllDownloads() = owner.pauseAllDownloads()
    fun resumeAllDownloads() = owner.resumeAllDownloads()
    fun retryAllDownloads() = owner.retryAllDownloads()
    fun clearFailedDownloads() = owner.clearFailedDownloads()
    fun clearDownloadQueue() = owner.clearDownloadQueue()
    fun moveDownloadToFront(id:String) = owner.moveDownloadToFront(id)
    fun cancelDownload() = owner.cancelDownload()
    fun downloadAudio(url:String) = owner.downloadAudio(url)
    fun saveOfflineCopy(song:Record,trigger:DownloadTrigger=DownloadTrigger.MANUAL,collection:String?=null) = owner.saveOfflineCopy(song, trigger, collection)
    fun downloadCollection(record:Record) = owner.downloadCollection(record)
    fun smartDownloadCandidates() = owner.smartDownloadCandidates()
    fun runSmartDownloads() = owner.runSmartDownloads()
    fun qualityProfileFor(track:Track) = owner.qualityProfileFor(track)
    fun downloadSizeBytes(id:String) = owner.downloadSizeBytes(id)
    fun verifyDownloads() = owner.verifyDownloads()
    fun removeDamagedDownloads() = owner.removeDamagedDownloads()
    fun clearDownloadError() = owner.clearDownloadError()
    fun removeSongDownload(song:Record) = owner.removeSongDownload(song)
    val remotePlaybackError get() = owner.remotePlaybackError
    val deviceEqSnapshot get() = owner.deviceEqSnapshot
    val deviceEqEnabled get() = owner.deviceEqEnabled
    val deviceEqSelection get() = owner.deviceEqSelection
    val deviceEqProfiles get() = owner.deviceEqProfiles
    val activeDeviceEq get() = owner.activeDeviceEq
    val soundSettings get() = owner.soundSettings
    fun refreshDeviceEq() = owner.refreshDeviceEq()
    fun enableDeviceEq(value:Boolean) = owner.enableDeviceEq(value)
    fun selectDeviceEq(key:String) = owner.selectDeviceEq(key)
    fun resetDeviceEq() = owner.resetDeviceEq()
    fun updateSoundSettings(next:AudioPreferences) = owner.updateSoundSettings(next)
    fun selectStreamingQuality(option:StreamOption) = owner.selectStreamingQuality(option)
    val sleepSeconds get() = owner.sleepSeconds
    val sleepTimerMinutes get() = owner.sleepTimerMinutes
    fun selectSleepTimerMinutes(minutes:Int) = owner.selectSleepTimerMinutes(minutes)
    val smartShuffle get() = owner.smartShuffle
    val smartShuffleBusy get() = owner.smartShuffleBusy
    val shuffleChoice get() = owner.shuffleChoice
    val videoModeSelected get() = owner.videoModeSelected
    val musicVideo get() = owner.musicVideo
    fun toggleMusicVideo(displayedLyrics:Boolean=true) = owner.toggleMusicVideo(displayedLyrics)
    fun closeMusicVideo() = owner.closeMusicVideo()
    var message get() = owner.message
        set(value) { owner.message = value }
    val mcp get() = owner.mcp
    fun importDebugHaptics(uri: Uri, mediaId: String) = owner.importDebugHaptics(uri, mediaId)
    fun startDebugHapticRecording() = owner.startDebugHapticRecording()
    fun stopDebugHapticRecording() = owner.stopDebugHapticRecording()
    fun exportDebugHapticRecording(uri:Uri) = owner.exportDebugHapticRecording(uri)
    fun clearDebugHaptics() = owner.clearDebugHaptics()
    fun navigate(to: Screen) = owner.navigate(to)
    fun open(requested: Record) = owner.open(requested)
    fun back() = owner.back()
    fun play(record: Record, index:Int=0, shuffled:Boolean=false) = owner.play(record, index, shuffled)
    fun retryNativePlayback() = owner.retryNativePlayback()
    fun setAudioSettings(speed:Float,pitch:Float) = owner.setAudioSettings(speed, pitch)
    fun startSleepTimer(minutes:Int) = owner.startSleepTimer(minutes)
    fun dismissPlayback() = owner.dismissPlayback()
    fun showPlayer() = owner.showPlayer()
    fun toggle() = owner.toggle()
    fun seek(fraction:Float) = owner.seek(fraction)
    fun next() = owner.next()
    fun previous() = owner.previous()
    fun previousSong() = owner.previousSong()
    fun toggleShuffle() = owner.toggleShuffle()
    fun setShuffleChoice(choice:ShuffleChoice) = owner.setShuffleChoice(choice)
    fun toggleRepeat() = owner.toggleRepeat()
    fun toggleLike(record:Record) = owner.toggleLike(record)
    fun importAudio(uri: Uri) = owner.importAudio(uri)
    fun setCover(record:Record,uri:Uri) = owner.setCover(record, uri)

    val playback: vesper.compose.model.SdkPlaybackState = object : vesper.compose.model.SdkPlaybackState {
        override val currentRecord get() = owner.currentRecord
        override val trackIndex get() = owner.trackIndex
        override val playing get() = owner.playing
        override val buffering get() = owner.buffering
        override val position get() = owner.position
        override val duration get() = owner.duration
        override val shuffle get() = owner.shuffle
        override val repeat get() = owner.repeat
        override val repeatOne get() = owner.repeatOne
        override val playbackSpeed get() = owner.playbackSpeed
        override val playbackPitch get() = owner.playbackPitch
    }

    // Shared host surfaces that require the underlying model.
    fun homeSections() = `in`.nishantapps.vesper.data.home.homeSections(owner)

    // Original renders its queue and device controls. Core owns mutations and storage.
    val remoteQueueContinuation get() = owner.remoteQueueContinuation
    val remoteQueueLoading get() = owner.remoteQueueLoading
    val remoteQueueError get() = owner.remoteQueueError
    val canLoadRecommendations get() = owner.canLoadRecommendations
    fun retryQueueRecommendations() = owner.retryQueueRecommendations()
    fun loadMoreRemoteQueue() = owner.loadMoreRemoteQueue()
    fun playQueueIndex(index: Int) = owner.playQueueIndex(index)
    fun moveQueueItem(from: Int, to: Int) = owner.moveQueueItem(from, to)
    fun removeQueueItem(index: Int) = owner.removeQueueItem(index)
    fun clearUpcomingQueue() = owner.clearUpcomingQueue()
    fun qualityBadgeFor(track: Track) = owner.qualityBadgeFor(track)
    val deviceIndexError get() = owner.deviceIndexError
    val deviceIndexLimited get() = owner.deviceIndexLimited
    val indexedMusicCount get() = owner.indexedMusicCount
    fun refreshDeviceMusicAccess() = owner.refreshDeviceMusicAccess()
    fun setDeviceIndexEnabled(enabled: Boolean) = owner.setDeviceIndexEnabled(enabled)

    @Composable fun ShareClipContent(song: Record, storyTarget: ClipShareTarget? = null) =
        `in`.nishantapps.vesper.ui.player.share.ShareClipContent(owner, song, storyTarget)
    @Composable fun YouTubeLoginScreen(onClose: () -> Unit) =
        `in`.nishantapps.vesper.ui.account.YouTubeLoginScreen(owner, onClose)
    @Composable fun BackupSettingsPanel() = `in`.nishantapps.vesper.ui.settings.BackupSettingsPanel(owner)
    @Composable fun DiscordRichPresenceSection() = `in`.nishantapps.vesper.ui.settings.DiscordRichPresenceSection(owner)
    @Composable fun YoutubeAccountSettingsPage(onLogin: () -> Unit) =
        `in`.nishantapps.vesper.ui.settings.YoutubeAccountSettingsPage(owner, onLogin)
    @Composable fun ExtensionCardContent(extension: InstalledExtension, card: ExtensionCard, modifier: Modifier = Modifier) =
        `in`.nishantapps.vesper.extensions.ExtensionCardContent(extension, card, owner, modifier)
    @Composable fun ExecutableScreen(extension: ExecutableExtension, route: String, top: Dp, bottom: Dp,
        openPanel: (String) -> Unit, fallback: @Composable () -> Unit, onCustomChrome: (Boolean) -> Unit = {}) =
        `in`.nishantapps.vesper.extensions.ExecutableScreen(extension, route, owner, top, bottom, openPanel, fallback, onCustomChrome)
    @Composable fun VesperSdkHome(top: Dp, bottom: Dp, content: @Composable (vesper.sdk.VesperData) -> Unit) =
        vesper.sdk.VesperSdkHome(owner, top, bottom, content)
}
