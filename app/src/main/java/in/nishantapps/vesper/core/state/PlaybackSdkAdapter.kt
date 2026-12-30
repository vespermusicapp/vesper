package `in`.nishantapps.vesper.core.state

import androidx.compose.runtime.snapshotFlow
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.model.Track
import `in`.nishantapps.vesper.core.model.FeatureFlags
import `in`.nishantapps.vesper.playback.*
import `in`.nishantapps.vesper.playback.audio.ParametricEq
import `in`.nishantapps.vesper.playback.audio.LevelingTarget
import `in`.nishantapps.vesper.playback.audio.EqPreset
import `in`.nishantapps.vesper.playback.audio.QualityPreference
import `in`.nishantapps.vesper.playback.insights.ShuffleChoice
import kotlinx.coroutines.flow.combine
import vesper.core.PlaybackPort
import vesper.core.QueueView
import vesper.sdk.*
import java.util.UUID

/** Android boundary. No MediaController, Track or Record leaves this adapter. */
internal class PlaybackSdkAdapter(private val model: RoomModel) : PlaybackPort {
    private fun Track.summary(record: Record) = Song(title.take(256), (artist ?: record.artist).take(256))

    private var formatTrack: String? = null
    private val formatTokens = LinkedHashMap<StreamOption, String>()
    private fun availableOptions(id: String?): List<StreamOption> {
        if (formatTrack != id) {
            formatTrack = id
            formatTokens.clear()
        }
        val active = ActiveAudioQuality.current.value?.takeIf { it.trackId == id && it.origin != PlaybackOrigin.LOCAL }
            ?: return emptyList()
        val listing = PlaybackQualitySelection.options.value.takeIf { it.trackId == id }
        val current = if (active.origin == PlaybackOrigin.YOUTUBE && active.selection != null)
            StreamOption(StreamChoice.entries.firstOrNull { it.quality == active.selection } ?: StreamChoice.LARGE,
                active.codec, active.bitrateKbps, active.itag, active.sampleRateHz, active.channels) else null
        val lossy = distinctStreamOptions(listing?.options.orEmpty() + listOfNotNull(current)
            .filterNot { listing?.options.orEmpty().any { option -> option.matches(active) } })
        val lossless = if (active.origin == PlaybackOrigin.MONOCHROME || listing?.losslessAvailable == true)
            StreamOption(StreamChoice.LOSSLESS, "FLAC", active.bitrateKbps.takeIf { active.codec == "FLAC" }) else null
        val result = (listOfNotNull(lossless) + lossy).take(24)
        formatTokens.keys.retainAll(result.toSet())
        return result
    }
    override val streamFormats = combine(ActiveAudioQuality.current, PlaybackQualitySelection.options,
        PlaybackQualitySelection.busy, snapshotFlow { model.currentRecord?.tracks?.getOrNull(model.trackIndex)?.id }) { format, listing, busy, id ->
        val active = format?.takeIf { it.trackId == id }
        val rows = availableOptions(id).map { option ->
            StreamFormat(formatTokens.getOrPut(option) { UUID.randomUUID().toString() }, option.codec, option.kbps,
                option.sampleRateHz, option.channels, option.choice == StreamChoice.LOSSLESS, active?.let(option::matches) == true)
        }
        StreamFormats(rows, active != null && active.origin != PlaybackOrigin.LOCAL &&
            (listing.trackId != id || listing.loading), busy)
    }
    override val details = snapshotFlow {
        PlayerDetails(durationMs(), model.sleepSeconds, FeatureFlags.SLEEP_TIMER, model.smartShuffleBusy, model.remotePlaybackError != null)
    }
    override val format = combine(ActiveAudioQuality.current, snapshotFlow { model.currentRecord?.tracks?.getOrNull(model.trackIndex)?.id }) { format, id ->
        format?.takeIf { it.trackId == id }?.let { AudioFormat(it.codec, it.bitrateKbps, it.sampleRateHz, it.bitDepth, it.channels) }
    }
    override val sound = snapshotFlow {
        val p = model.soundSettings
        SoundSettings(QualityPolicy.valueOf(p.quality.name), p.equalizer, p.bands.toList(), p.normalization,
            p.skipSilence, p.balance, p.crossfadeSeconds, p.adaptiveCrossfade, Leveling.valueOf(p.levelingTarget.name),
            ParametricSettings(p.parametric.enabled, p.parametric.frequencies.toList(), p.parametric.qHundredths.toList(), p.parametric.preampDb))
    }
    override fun setSound(settings: SoundSettings): Boolean {
        val old = model.soundSettings
        val next = old.copy(quality = QualityPreference.valueOf(settings.quality.name), equalizer = settings.equalizer,
            preset = if (old.bands == settings.bands) old.preset else EqPreset.CUSTOM, bands = settings.bands.toList(),
            normalization = settings.normalization, skipSilence = settings.skipSilence, balance = settings.balance,
            crossfadeSeconds = settings.crossfadeSeconds, adaptiveCrossfade = settings.adaptiveCrossfade,
            levelingTarget = LevelingTarget.valueOf(settings.leveling.name),
            parametric = settings.parametric?.let { ParametricEq(it.enabled, it.frequencies.toList(), it.qHundredths.toList(), it.preampDb) } ?: old.parametric)
        model.updateSoundSettings(next)
        return model.soundSettings == next
    }
    override fun command(command: PlayerCommand): Boolean = when (command) {
        is PlayerCommand.SetPlaying -> model.setSdkPlaying(command.playing)
        is PlayerCommand.SetRepeat -> model.setSdkRepeat(command.mode)
        is PlayerCommand.SetShuffle -> {
            model.setShuffleChoice(ShuffleChoice.valueOf(command.mode.name))
            model.shuffleChoice.name == command.mode.name || (command.mode == ShuffleMode.SMART && model.smartShuffleBusy)
        }
        is PlayerCommand.SleepTimer -> {
            if (command.minutes > 0 && !FeatureFlags.SLEEP_TIMER) false else {
                model.startSleepTimer(command.minutes); true
            }
        }
        PlayerCommand.RequestFormats -> {
            val id = model.currentRecord?.tracks?.getOrNull(model.trackIndex)?.id
            if (id == null) false else { PlaybackQualitySelection.requestedTrack.value = id; true }
        }
        is PlayerCommand.SelectFormat -> {
            val id = model.currentRecord?.tracks?.getOrNull(model.trackIndex)?.id
            val option = availableOptions(id).firstOrNull { formatTokens[it] == command.token }
            if (option == null || PlaybackQualitySelection.busy.value) false else { model.selectStreamingQuality(option); true }
        }
        PlayerCommand.Retry -> { model.retryNativePlayback(); true }
        PlayerCommand.Dismiss -> { model.dismissPlayback(); true }
    }
    override val audio = snapshotFlow {
        AudioState(
            if (model.smartShuffle) ShuffleMode.SMART else if (model.shuffle) ShuffleMode.RANDOM else ShuffleMode.OFF,
            if (model.repeatOne) RepeatMode.ONE else if (model.repeat) RepeatMode.ALL else RepeatMode.OFF,
            model.playbackSpeed, model.playbackPitch
        )
    }
    override fun setAudio(speed: Float, pitch: Float) = model.setAudioSettings(speed, pitch)

    override val playback = snapshotFlow {
        val record = model.currentRecord
        val song = record?.tracks?.getOrNull(model.trackIndex)?.summary(record)
        Playback(song, model.playing, model.buffering, model.ready)
    }
    override val progress = snapshotFlow {
        Progress(model.position.coerceAtLeast(0), durationMs())
    }
    override val revisions = snapshotFlow { queue().revision }
    override fun ready() = model.ready
    override fun hasTrack() = model.currentRecord?.tracks?.getOrNull(model.trackIndex) != null
    override fun durationMs() = model.duration.coerceAtLeast(0L)
    override fun seekTo(positionMs: Long) = model.seekSdkPosition(positionMs)

    override fun transport(command: Transport) {
        when (command) {
            Transport.TOGGLE -> model.toggle()
            Transport.NEXT -> model.next()
            Transport.PREVIOUS -> model.previous()
            Transport.PREVIOUS_SONG -> model.previousSong()
            Transport.TOGGLE_SHUFFLE -> model.toggleShuffle()
            Transport.CYCLE_REPEAT -> model.toggleRepeat()
        }
    }

    // The model replaces its immutable list on every queue edit. Also invalidate on advance.
    private var lastTracks: List<Track>? = null
    private var lastIndex = -1
    private var token = UUID.randomUUID().toString()

    override fun queue(): QueueView {
        val record = model.currentRecord
        val tracks = record?.tracks.orEmpty()
        val index = model.trackIndex.takeIf { it in tracks.indices } ?: -1
        if (tracks !== lastTracks || index != lastIndex) {
            token = UUID.randomUUID().toString()
            lastTracks = tracks
            lastIndex = index
        }
        return object : QueueView {
            override val revision = token
            override val current = index
            override val total = tracks.size
            override fun song(index: Int) = tracks[index].summary(checkNotNull(record))
        }
    }

    override fun edit(command: QueueCommand): Boolean {
        if (!model.sdkQueueMatchesController()) return false
        val size = model.currentRecord?.tracks?.size ?: return false
        return when (command) {
            is QueueCommand.Play -> { model.playQueueIndex(command.index); true }
            is QueueCommand.Move -> model.moveQueueItem(command.from, command.to)
            is QueueCommand.Remove -> {
                model.removeQueueItem(command.index)
                model.currentRecord?.tracks?.size == size - 1
            }
            QueueCommand.ClearUpcoming -> {
                model.clearUpcomingQueue()
                model.currentRecord?.tracks?.lastIndex == model.trackIndex
            }
        }
    }
}
