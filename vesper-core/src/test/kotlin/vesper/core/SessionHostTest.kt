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
        assertTrue(api.player.playback.first() is Reply.Value)
        assertEquals(error(Failure.DENIED), api.player.send(Transport.TOGGLE))
    }

    @Test fun closeTerminatesSubscriptionsAndBlocksOldHandles() = runBlocking {
        val session = host.open(all)
        val events = withTimeout(3000) {
            session.api.player.progress.onEach { if (it is Reply.Value) session.close() }.toList()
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
