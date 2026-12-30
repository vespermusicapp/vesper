package vesper.core

import kotlinx.coroutines.flow.Flow
import vesper.sdk.*

/**
 * Only trusted transport code invokes this dispatcher. All calls still pass through the
 * activated session's API, so the same capability and validation rules apply to each client.
 */
class SdkEndpoint(private val api: VesperSdk) {
    @Suppress("UNCHECKED_CAST")
    suspend fun <T> call(request: SdkCall<T>): Reply<T> = when (val request = request as SdkCall<*>) {
        is SdkCall.Player -> api.player.command(request.command)
        is SdkCall.Send -> api.player.send(request.command)
        is SdkCall.Seek -> api.player.seekTo(request.positionMs)
        is SdkCall.Audio -> api.player.setAudio(request.speed, request.pitch)
        is SdkCall.Sound -> api.player.setSound(request.settings)
        is SdkCall.Queue -> api.queue.page(request.offset, request.limit, request.revision)
        is SdkCall.EditQueue -> api.queue.send(request.revision, request.command)
        is SdkCall.Search -> api.media.search(request.query, request.online)
        is SdkCall.SearchCatalog -> api.catalog.searchPage(request.query, request.kind, request.online, request.cursor)
        is SdkCall.Collection -> api.catalog.collection(request.token, request.offset, request.limit)
        is SdkCall.Cover -> api.catalog.artwork(request.token, request.edge)
        is SdkCall.Media -> api.media.send(request.action)
        is SdkCall.OpenHost -> api.host.open(request.surface)
        is SdkCall.StorageRead -> api.storage.read(request.key)
        is SdkCall.StorageWrite -> api.storage.write(request.key, request.value)
        is SdkCall.StorageRemove -> api.storage.remove(request.key)
        SdkCall.StorageKeys -> api.storage.keys()
    } as Reply<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> watch(request: SdkWatch<T>): Flow<Reply<T>> = when (val request = request as SdkWatch<*>) {
        SdkWatch.PlaybackState -> api.player.playback
        SdkWatch.ProgressState -> api.player.progress
        SdkWatch.Audio -> api.player.audio
        SdkWatch.PlayerDetailsState -> api.player.details
        SdkWatch.Format -> api.player.format
        SdkWatch.StreamOptions -> api.player.streamFormats
        SdkWatch.Sound -> api.player.sound
        SdkWatch.QueueRevision -> api.queue.revisions
        SdkWatch.Discovery -> api.catalog.discoveryStatus
        SdkWatch.Recommendations -> api.media.recommendations
        SdkWatch.Home -> api.catalog.homeSections
        SdkWatch.Current -> api.catalog.currentItem
        SdkWatch.DownloadCounts -> api.media.downloads
        SdkWatch.DownloadSettingsState -> api.downloads.downloadSettings
        SdkWatch.DownloadStorage -> api.downloads.downloadUsage
        SdkWatch.LineLyrics -> api.media.lyrics
        SdkWatch.WordLyrics -> api.lyrics.timedLyrics
        SdkWatch.VideoOpen -> api.media.videoOpen
        SdkWatch.Video -> api.video.video
        SdkWatch.Account -> api.account.account
        SdkWatch.Settings -> api.settings.settings
        is SdkWatch.Browse -> api.library.browse(request.shelf, request.offset, request.limit)
        is SdkWatch.Transfers -> api.downloads.transfers(request.offset, request.limit)
    } as Flow<Reply<T>>
}
