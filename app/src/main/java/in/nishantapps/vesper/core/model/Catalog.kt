package `in`.nishantapps.vesper.core.model

import `in`.nishantapps.vesper.data.catalog.*

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color

typealias Source = vesper.compose.model.SdkSource
typealias Screen = vesper.compose.model.SdkScreen
typealias Track = vesper.compose.model.SdkTrack
typealias Record = vesper.compose.model.SdkAlbum

internal val Record.isNativePlaylist get()=id.startsWith("vesper-playlist-")
internal val Record.isGeneratedMix get()=id.startsWith("vesper-mix-")
internal val Record.isCuratedQueue get()=isNativePlaylist || isGeneratedMix

/** A single song starts playback; collections and artists remain browse destinations. */
internal fun Record.playsDirectlyOnTap(): Boolean =
    !isDemo && !isNativePlaylist && (remoteKind == YouTubeKind.SONG || (source == Source.LOCAL && tracks.size == 1))
