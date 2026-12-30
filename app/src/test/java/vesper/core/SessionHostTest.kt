package vesper.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import vesper.sdk.*

class SessionHostTest {
    private val port = Fake()
    private val host = SessionHost(port, Dispatchers.Unconfined)
    private val all = Capability.entries.toSet()
    private class Media : MediaPort {
        var actions = 0
        val waiting = CompletableDeferred<Unit>()
        override val discoveryStatus = flowOf(DiscoveryStatus(false,false,false,false))
        override val recommendations = flowOf(RecommendationStatus(false,false,false))
        override val homeSections = flowOf(emptyList<MediaSection>())
        override val currentItem = flowOf<MediaItem?>(null)
        override val downloadSettings = flowOf(DownloadSettings(DownloadTier.HIGH, true, false, false, 10, false))
        override val downloadUsage = flowOf(DownloadUsage(0,0,0,0))
        override val timedLyrics = flowOf(TimedLyrics(emptyList(), 0, false))
        override val video = flowOf(VideoState(false,false,false,false,0,0))
        override fun transfers(offset: Int, limit: Int) = flowOf(emptyList<DownloadEntry>())
        override suspend fun searchPage(query: String, kind: MediaKind?, online: Boolean, cursor: String?) =
            SearchPage(listOf(MediaItem("token", "song", "artist", 1)), null)
        override suspend fun collection(token: String, offset: Int, limit: Int): CollectionPage? = null
        override suspend fun artwork(token: String, edge: Int): Artwork? = null
        override val downloads = flowOf(Downloads(1,2,3,4))
        override val lyrics = flowOf(Lyrics(emptyList(), ""))
        override val account = flowOf(AccountStatus.CONNECTED)
        override val settings = flowOf(Preferences(true))
        override val videoOpen = flowOf(false)
        override fun browse(shelf: Shelf, offset: Int, limit: Int) = flowOf(emptyList<MediaItem>())
        override suspend fun search(term: String, online: Boolean): List<MediaItem> {
            waiting.await()
            return List(60) { MediaItem("token", "song", "artist", 1) }
        }
        override fun execute(action: Action): Boolean { actions++; return true }
    }

    @Test fun mediaDeniesByDefaultBeforeOpeningBackend() = runBlocking {
        val api = SessionHost(port, Dispatchers.Unconfined) { error("no adapter expected") }.open().api
        assertEquals(SDK_VERSION, api.version)
        val denied = error(Failure.DENIED)
        with(api.media) {
            assertEquals(denied, downloads.first())
            assertEquals(denied, lyrics.first())
            assertEquals(denied, settings.first())
            assertEquals(denied, account.first())
            assertEquals(denied, videoOpen.first())
            assertEquals(denied, nowPlaying.value)
            Shelf.entries.forEach { assertEquals(denied, browse(it).first()) }
            assertEquals(denied, search("test", true))
            assertEquals(denied, send(Action.PauseDownloads(true)))
        }
    }

    @Test fun transportClientRoutesThroughEndpoint() = runBlocking {
        val session = host.open(setOf(Capability.PLAYER_READ, Capability.PLAYER_CONTROL))
        val endpoint = SdkEndpoint(session.api)
        val disconnected = MutableStateFlow(false)
        val channel = object : SdkTransport {
            override val version = SDK_VERSION
            override val grants = MutableStateFlow(session.api.media.grants)
            override val closed = disconnected
            override suspend fun <T> call(request: SdkCall<T>): Reply<T> = endpoint.call(request)
            override fun <T> watch(request: SdkWatch<T>): Flow<Reply<T>> = endpoint.watch(request)
            override fun close() { session.close(); disconnected.value = true; grants.value = emptySet() }
        }
        val client = TransportSdk(channel, this)
        try {
            assertEquals(Reply.Value(Unit), client.player.send(Transport.NEXT))
            assertEquals(listOf(Transport.NEXT), port.actions)
            assertEquals(error(Failure.DENIED), client.queue.page())
            assertTrue(client.player.playback.first() is Reply.Value<*>)
        } finally { client.close() }
        assertEquals(error(Failure.CLOSED), client.player.send(Transport.NEXT))
        assertTrue(client.media.grants.isEmpty())
    }

    @Test fun endpointCannotBypassSessionGrants() = runBlocking {
        val session = host.open(setOf(Capability.PLAYER_READ))
        val endpoint = SdkEndpoint(session.api)
        assertEquals(error(Failure.DENIED), endpoint.call(SdkCall.Send(Transport.NEXT)))
        assertEquals(error(Failure.DENIED), endpoint.watch(SdkWatch.QueueRevision).first())
        assertTrue(endpoint.watch(SdkWatch.PlaybackState).first() is Reply.Value<*>)
        session.close()
        assertEquals(error(Failure.CLOSED), endpoint.call(SdkCall.Seek(0)))
        assertEquals(error(Failure.CLOSED), endpoint.watch(SdkWatch.PlaybackState).first())
    }

    @Test fun trustedHostSurfaceRequiresGrantAndRejectsAfterClose() = runBlocking {
        var opened = 0
        val noGrant = host.open(hostUi = { opened++; true })
        assertEquals(error(Failure.DENIED), noGrant.api.host.open(HostSurface.ACCOUNT))
        val session = host.open(setOf(Capability.HOST_UI)) { opened++; true }
        assertEquals(Reply.Value(Unit), session.api.host.open(HostSurface.CAST))
        session.close()
        assertEquals(error(Failure.CLOSED), session.api.host.open(HostSurface.CAST))
        assertEquals(1, opened)
    }

    @Test fun advancedNativePagesRequireBothGrants() = runBlocking {
        var opened = 0
        val basic = host.open(setOf(Capability.HOST_UI)) { opened++; true }
        assertEquals(error(Failure.DENIED), basic.api.host.open(HostSurface.MCP))
        val advancedOnly = host.open(setOf(Capability.HOST_ADVANCED_UI)) { opened++; true }
        assertEquals(error(Failure.DENIED), advancedOnly.api.host.open(HostSurface.BACKUP))
        val both = host.open(setOf(Capability.HOST_UI, Capability.HOST_ADVANCED_UI)) { opened++; true }
        assertEquals(Reply.Value(Unit), both.api.host.open(HostSurface.INTEGRATIONS))
        assertEquals(1, opened)
        both.close()
        assertEquals(error(Failure.CLOSED), both.api.host.open(HostSurface.PLAYLIST_TOOLS))
    }

    @Test fun isolatedPackStorageIsPermissionCheckedAndBounded() = runBlocking {
        class Store : PackStoragePort {
            var values = emptyMap<String, String>()
            override fun snapshot() = values
            override fun replace(values: Map<String, String>): Boolean {
                this.values = PackStoragePolicy.checked(values)
                return true
            }
        }
        val first = Store()
        val second = Store()
        val denied = host.open(storage = first)
        assertEquals(error(Failure.DENIED), denied.api.storage.read("theme"))
        assertEquals(error(Failure.DENIED), denied.api.storage.write("theme", "dark"))
        val session = host.open(setOf(Capability.PACK_STORAGE_READ, Capability.PACK_STORAGE_WRITE), storage = first)
        val endpoint = SdkEndpoint(session.api)
        assertEquals(Reply.Value(Unit), endpoint.call(SdkCall.StorageWrite("theme", "dark")))
        assertEquals(Reply.Value("dark"), endpoint.call(SdkCall.StorageRead("theme")))
        assertEquals(Reply.Value(listOf("theme")), endpoint.call(SdkCall.StorageKeys))
        assertEquals(error(Failure.INVALID_ARGUMENT), endpoint.call(SdkCall.StorageWrite("../path", "x")))
        assertEquals(error(Failure.INVALID_ARGUMENT), endpoint.call(SdkCall.StorageWrite("large", "x".repeat(4097))))
        repeat(7) { n -> assertEquals(Reply.Value(Unit), session.api.storage.write("large$n", "x".repeat(4096))) }
        assertEquals(error(Failure.REJECTED), session.api.storage.write("overflow", "x".repeat(4096)))
        val other = host.open(setOf(Capability.PACK_STORAGE_READ), storage = second)
        assertEquals(Reply.Value(null), other.api.storage.read("theme"))
        assertEquals(error(Failure.DENIED), other.api.storage.remove("theme"))
        session.close()
        assertEquals(error(Failure.CLOSED), endpoint.call(SdkCall.StorageRemove("theme")))
        assertEquals("dark", first.values["theme"])
        denied.close(); other.close()
        Unit
    }

    @Test fun expandedMediaPermissionAndInputChecks() = runBlocking {
        val backend = Media()
        val session = SessionHost(port, Dispatchers.Unconfined) { backend }.open(setOf(Capability.LIBRARY_READ))
        val api = session.api.media
        assertEquals(error(Failure.DENIED), api.homeSections.first())
        assertEquals(error(Failure.DENIED), api.transfers().first())
        assertEquals(error(Failure.DENIED), api.artwork("token"))
        assertEquals(error(Failure.DENIED), api.searchPage("test", MediaKind.ALBUM, true))
        assertEquals(error(Failure.INVALID_ARGUMENT), api.collection("token", limit=51))
        assertEquals(error(Failure.DENIED), api.send(Action.DeletePlaylist("token")))
        assertTrue(api.searchPage("test", MediaKind.SONG, false) is Reply.Value<*>)
        session.close()
        assertEquals(error(Failure.CLOSED), api.searchPage("test", null, false))
    }

    @Test fun permissionsAreIndependentAndBounded() = runBlocking {
        val backend = Media()
        val session = SessionHost(port, Dispatchers.Unconfined) { backend }.open(
            setOf(Capability.LIBRARY_EDIT, Capability.LIBRARY_READ, Capability.DOWNLOAD_READ))
        with(session.api.media) {
            assertEquals(error(Failure.INVALID_ARGUMENT), send(Action.CreatePlaylist("  ")))
            assertEquals(error(Failure.INVALID_ARGUMENT), browse(Shelf.LIKED, limit = 51).first())
            assertEquals(error(Failure.INVALID_ARGUMENT), search("a".repeat(201)))
            assertEquals(error(Failure.DENIED), search("song", true))
            assertEquals(error(Failure.DENIED), send(Action.Like("track", true)))
            assertEquals(error(Failure.DENIED), send(Action.PauseDownloads(true)))
            assertEquals(Reply.Value(Downloads(1,2,3,4)), downloads.first())
            assertEquals(Reply.Value(Unit), send(Action.CreatePlaylist("test")))
            assertEquals(1, backend.actions)
            backend.waiting.complete(Unit)
            assertEquals(40, (search("song") as Reply.Value).data.size)
            session.close()
            assertEquals(error(Failure.CLOSED), send(Action.CreatePlaylist("second")))
            assertEquals(1, backend.actions)
        }
    }

    @Test fun revokeDuringSearchDiscardsResultsAndClearsState() = runBlocking {
        val backend = Media()
        val session = SessionHost(port, Dispatchers.Unconfined) { backend }.open(all)
        val api = session.api.media
        assertEquals(Reply.Value(port.playback.value), api.nowPlaying.value)
        val job = async(start = CoroutineStart.UNDISPATCHED) { api.search("example", true) }
        session.close()
        backend.waiting.complete(Unit)
        assertEquals(error(Failure.CLOSED), job.await())
        assertEquals(error(Failure.CLOSED), api.nowPlaying.value)
        assertTrue(api.grants.isEmpty())
    }

    private fun error(reason: Failure) = Reply.Error(reason)

    @Test fun noGrantsNoReadsOrActions() = runBlocking {
        val api = host.open().api
        val denied = error(Failure.DENIED)
        assertEquals(denied, api.player.playback.single())
        assertEquals(denied, api.player.progress.single())
        assertEquals(denied, api.queue.revisions.single())
        assertEquals(denied, api.queue.page())
        assertEquals(denied, api.player.send(Transport.NEXT))
        assertEquals(denied, api.player.seekTo(1))
        assertEquals(denied, api.queue.send("1", QueueCommand.Remove(3)))
        assertEquals(0, port.calls)
    }

    @Test fun grantInputCannotBeModifiedAfterOpening() = runBlocking {
        val grants = mutableSetOf(Capability.PLAYER_READ)
        val api = host.open(grants).api
        grants.add(Capability.PLAYER_CONTROL)
        assertTrue(api.player.playback.first() is Reply.Value<*>)
        assertEquals(error(Failure.DENIED), api.player.send(Transport.TOGGLE))
    }

    @Test fun closeTerminatesSubscriptionsAndBlocksOldHandles() = runBlocking {
        val session = host.open(all)
        val events = withTimeout(3000) {
            session.api.player.progress.onEach { if (it is Reply.Value<*>) session.close() }.toList()
        }
        assertEquals(listOf(Reply.Value(Progress(0,100)), error(Failure.CLOSED)), events)
        assertEquals(error(Failure.CLOSED), session.api.queue.page())
        assertEquals(error(Failure.CLOSED), session.api.player.send(Transport.NEXT))
        assertEquals(error(Failure.CLOSED), session.api.player.playback.single())
    }

    @Test fun closingHostRevokesAllSessions() = runBlocking {
        val a = host.open(all)
        val b = host.open(all)
        host.close()
        host.close()
        assertEquals(error(Failure.CLOSED), a.api.player.seekTo(0))
        assertEquals(error(Failure.CLOSED), b.api.queue.page())
        assertTrue(runCatching { host.open() }.isFailure)
    }

    @Test fun transportChecksReadinessAndTrack() = runBlocking {
        val api = host.open(setOf(Capability.PLAYER_CONTROL)).api
        port.connected = false
        assertEquals(error(Failure.NOT_READY), api.player.send(Transport.NEXT))
        port.connected = true
        port.loaded = false
        assertEquals(error(Failure.NO_TRACK), api.player.send(Transport.NEXT))
        port.loaded = true
        Transport.entries.forEach { assertEquals(Reply.Value(Unit), api.player.send(it)) }
        assertEquals(Transport.entries.toList(), port.actions)
    }

    @Test fun expandedPlaybackPermissionsAndBounds() = runBlocking {
        val api = host.open(all).api
        val noGrants = host.open(emptySet()).api
        assertEquals(error(Failure.DENIED), noGrants.player.command(PlayerCommand.Dismiss))
        assertEquals(error(Failure.INVALID_ARGUMENT), api.player.command(PlayerCommand.SleepTimer(61)))
        assertEquals(Reply.Value(Unit), api.player.command(PlayerCommand.SetRepeat(RepeatMode.ONE)))
        val sound = port.sound.value
        assertEquals(error(Failure.DENIED), noGrants.player.setSound(sound))
        assertEquals(error(Failure.INVALID_ARGUMENT), api.player.setSound(sound.copy(bands = listOf(9))))
        assertEquals(Reply.Value(Unit), api.player.setSound(sound.copy(crossfadeSeconds = 5)))
        assertEquals(5, port.sound.value.crossfadeSeconds)
    }

    @Test fun audioSettingsRequirePermissionAndValidRange() = runBlocking {
        val denied = host.open(emptySet()).api
        assertEquals(error(Failure.DENIED), denied.player.setAudio(1f, 1f))
        val api = host.open(all).api
        assertEquals(error(Failure.INVALID_ARGUMENT), api.player.setAudio(Float.NaN, 1f))
        assertEquals(error(Failure.INVALID_ARGUMENT), api.player.setAudio(1f, 2f))
        assertEquals(Reply.Value(Unit), api.player.setAudio(1.5f, 1.1f))
        assertEquals(1.5f, port.audio.value.speed)
    }

    @Test fun seekUsesMillisecondsAndRejectsOutOfRange() = runBlocking {
        val api = host.open(all).api
        for (position in listOf(-1L,101L,Long.MAX_VALUE))
            assertEquals(error(Failure.INVALID_ARGUMENT), api.player.seekTo(position))
        assertNull(port.seek)
        assertEquals(Reply.Value(Unit), api.player.seekTo(100))
        assertEquals(100L, port.seek)
    }

    @Test fun pageBoundsAndDuplicateOccurrences() = runBlocking {
        val api = host.open(all).api
        val bad = error(Failure.INVALID_ARGUMENT)
        assertEquals(bad, api.queue.page(-1))
        assertEquals(bad, api.queue.page(Int.MAX_VALUE))
        assertEquals(bad, api.queue.page(limit = 51))
        assertEquals(bad, api.queue.page(limit = 0))
        val page = (api.queue.page(2, 50) as Reply.Value).data
        assertEquals(4, page.total)
        assertEquals(2, page.songs.size)
        assertEquals(page.songs[0], page.songs[1])
        assertEquals(Reply.Value(Unit), api.queue.send(page.revision, QueueCommand.Remove(3)))
        assertEquals(QueueCommand.Remove(3), port.lastEdit)
    }

    @Test fun staleEditsAndPaginationRejected() = runBlocking {
        val api = host.open(all).api
        val revision = (api.queue.page() as Reply.Value).data.revision
        port.revisions.value = "2"
        assertEquals(error(Failure.STALE_QUEUE), api.queue.page(1, 2, revision))
        assertEquals(error(Failure.STALE_QUEUE), api.queue.send(revision, QueueCommand.ClearUpcoming))
        assertNull(port.lastEdit)
    }

    @Test fun queueEditsCannotTouchCurrentOrHistory() = runBlocking {
        val api = host.open(all).api
        listOf(QueueCommand.Move(2,1), QueueCommand.Move(0,3), QueueCommand.Move(2,2),
            QueueCommand.Remove(1), QueueCommand.Remove(4), QueueCommand.Play(-1)).forEach {
            assertEquals(error(Failure.INVALID_ARGUMENT), api.queue.send("1", it))
        }
        assertNull(port.lastEdit)
        port.accept = false
        assertEquals(error(Failure.REJECTED), api.queue.send("1", QueueCommand.Move(2,3)))
    }

    @Test fun editAndPlaybackCapabilitiesAreIndependent() = runBlocking {
        val editor = host.open(setOf(Capability.QUEUE_READ, Capability.QUEUE_EDIT)).api
        val player = host.open(setOf(Capability.QUEUE_READ, Capability.PLAYER_CONTROL)).api
        assertEquals(error(Failure.DENIED), editor.queue.send("1", QueueCommand.Play(1)))
        assertEquals(error(Failure.DENIED), player.queue.send("1", QueueCommand.Remove(2)))
        assertEquals(Reply.Value(Unit), player.queue.send("1", QueueCommand.Play(0)))
        assertEquals(Reply.Value(Unit), editor.queue.send("1", QueueCommand.Move(2,3)))
    }

    private class Fake : PlaybackPort {
        var calls = 0
        var connected = true
        var loaded = true
        var seek: Long? = null
        var lastEdit: QueueCommand? = null
        var accept = true
        val actions = mutableListOf<Transport>()
        override val streamFormats = MutableStateFlow(StreamFormats(emptyList(), false, false))
        override val details = MutableStateFlow(PlayerDetails(100, 0, true, false, false))
        override val format = MutableStateFlow<AudioFormat?>(null)
        override val sound = MutableStateFlow(SoundSettings(QualityPolicy.AUTO, false, List(5) { 0 }, false, false, 0, 0, false))
        override fun setSound(settings: SoundSettings): Boolean { sound.value = settings; return true }
        override fun command(command: PlayerCommand): Boolean = accept
        override val audio = MutableStateFlow(AudioState(ShuffleMode.OFF, RepeatMode.OFF, 1f, 1f))
        override fun setAudio(speed: Float, pitch: Float) { audio.value = audio.value.copy(speed = speed, pitch = pitch) }
        override val playback = MutableStateFlow(Playback(null,false,false,true))
        override val progress = MutableStateFlow(Progress(0,100))
        override val revisions = MutableStateFlow("1")
        override fun ready(): Boolean { calls++; return connected }
        override fun hasTrack() = loaded
        override fun durationMs() = 100L
        override fun seekTo(positionMs: Long) { seek = positionMs }
        override fun transport(command: Transport) { actions.add(command) }
        override fun edit(command: QueueCommand): Boolean { lastEdit = command; return accept }
        override fun queue(): QueueView {
            calls++
            return object : QueueView {
                override val current = 1
                override val total = 4
                override val revision = revisions.value
                override fun song(index: Int) = Song("Repeated", "Test")
            }
        }
    }
}
