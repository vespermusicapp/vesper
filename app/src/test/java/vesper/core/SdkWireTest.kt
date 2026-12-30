package vesper.core

import org.junit.Assert.*
import org.junit.Test
import vesper.sdk.*
import vesper.sdk.ui.*

class SdkWireTest {
    @Test fun allRequestsRoundTrip() {
        val calls = listOf<SdkCall<*>>(
            SdkCall.Player(PlayerCommand.SetPlaying(true)), SdkCall.Send(Transport.NEXT),
            SdkCall.Seek(123), SdkCall.Audio(1f, 1f),
            SdkCall.Sound(SoundSettings(QualityPolicy.AUTO, false, List(5) { 0 },
                false, false, 0, 0, false)),
            SdkCall.Queue(0, 25, null), SdkCall.EditQueue("rev", QueueCommand.Move(1, 2)),
            SdkCall.Search("local", false), SdkCall.SearchCatalog("album", MediaKind.ALBUM, false, null),
            SdkCall.Collection("item", 0, 25), SdkCall.Cover("item", 256),
            SdkCall.Media(Action.Like("item", true)), SdkCall.OpenHost(HostSurface.CAST),
            SdkCall.StorageRead("theme"), SdkCall.StorageWrite("theme", "dark"),
            SdkCall.StorageRemove("theme"), SdkCall.StorageKeys
        )
        val watches = listOf<SdkWatch<*>>(
            SdkWatch.PlaybackState, SdkWatch.ProgressState, SdkWatch.Audio,
            SdkWatch.PlayerDetailsState, SdkWatch.Format, SdkWatch.StreamOptions, SdkWatch.Sound,
            SdkWatch.QueueRevision, SdkWatch.Discovery, SdkWatch.Recommendations, SdkWatch.Home,
            SdkWatch.Current, SdkWatch.DownloadCounts, SdkWatch.DownloadSettingsState,
            SdkWatch.DownloadStorage, SdkWatch.LineLyrics, SdkWatch.WordLyrics, SdkWatch.VideoOpen,
            SdkWatch.Video, SdkWatch.Account, SdkWatch.Settings, SdkWatch.Browse(Shelf.RECENT, 0, 10),
            SdkWatch.Transfers(0, 25)
        )
        val operations = mutableSetOf<String>()
        calls.forEach { request ->
            val packet = SdkWire.encodeRequest(request)
            assertTrue(operations.add(packet.operation))
            assertEquals(request, SdkWire.decodeCall(packet.operation, packet.bytes))
            assertEquals(Reply.Error(Failure.DENIED),
                SdkWire.decodeReply<Any?>(request, SdkWire.encodeReply(packet.operation, Reply.Error(Failure.DENIED))))
        }
        watches.forEach { request ->
            val packet = SdkWire.encodeRequest(request)
            assertTrue(operations.add(packet.operation))
            assertEquals(request, SdkWire.decodeWatch(packet.operation, packet.bytes))
        }
        assertEquals(40, operations.size)
    }

    @Test fun nullableListAndArtworkReplies() {
        val nullReply = SdkWire.encodeReply("watch.Format", Reply.Value(null))
        assertEquals(Reply.Value(null), SdkWire.decodeReply<AudioFormat?>(SdkWatch.Format, nullReply))
        val items = listOf(MediaItem("session-token", "Title", "Artist", 1))
        assertEquals(Reply.Value(items), SdkWire.decodeReply<List<MediaItem>>(SdkCall.Search("x", false),
            SdkWire.encodeReply("call.Search", Reply.Value(items))))
        val bytes = ByteArray(256 * 1024) { it.toByte() }
        val encoded = SdkWire.encodeReply("call.Cover", Reply.Value(Artwork("image/jpeg", 512, 512, bytes)))
        assertTrue(encoded.size <= SdkWire.MAX_RESULT)
        val reply = SdkWire.decodeReply<Artwork>(SdkCall.Cover("token", 512), encoded) as Reply.Value
        assertArrayEquals(bytes, reply.data.bytes)
    }

    @Test fun invalidWireShapesAndOversizedPayloadsRejected() {
        fun rejects(block: () -> Unit) { assertTrue(runCatching(block).isFailure) }
        val packet = SdkWire.encodeRequest(SdkCall.Seek(1))
        rejects { SdkWire.decodeWatch(packet.operation, packet.bytes) }
        rejects { SdkWire.decodeCall("call.Unknown", packet.bytes) }
        rejects { SdkWire.decodeCall(packet.operation, ByteArray(SdkWire.MAX_REQUEST + 1)) }
        rejects { SdkWire.decodeCall(packet.operation, ("[".repeat(65) + "]".repeat(65)).encodeToByteArray()) }
        rejects { SdkWire.decodeCall(packet.operation, byteArrayOf(0xc0.toByte(), 0x80.toByte())) }
        rejects { SdkWire.decodeCall(packet.operation, """{"positionMs":1,"extra":true}""".encodeToByteArray()) }
        rejects { SdkWire.decodeReply<Unit>(SdkCall.Seek(1), """{"value":{},"error":"DENIED"}""".encodeToByteArray()) }
        rejects { SdkWire.encodeReply("call.Cover", Reply.Value(Artwork("image/jpeg", 1, 1, ByteArray(256 * 1024 + 1)))) }
    }

    @Test fun uiDocumentsAndEventsRoundTripThenValidate() {
        val document = UiDocument(12, UiNode("root", UiKind.COLUMN, children = listOf(
            UiNode("search", UiKind.TEXT_FIELD, text = "a [quoted] \"value\"", events = setOf(UiEventKind.INPUT)),
            UiNode("art", UiKind.ARTWORK, image = UiImage.MediaArtwork("token")),
            UiNode("icon", UiKind.ICON, iconAsset = "assets/icons/custom.svg",
                iconTint = UiIconTint.FOREGROUND, iconAnimation = UiIconAnimation.SPIN, iconAnimationMs = 750)
        )))
        val received = SdkWire.decodeDocument(SdkWire.encodeDocument(document))
        assertEquals(document, received)
        assertTrue(UiValidation.valid(received))
        val event = UiEvent(12, "search", UiEventKind.INPUT, text = "query")
        assertTrue(UiValidation.validEvent(received, SdkWire.decodeEvent(SdkWire.encodeEvent(event))))
        assertFalse(UiValidation.validEvent(received, event.copy(revision = 11)))
    }

    @Test fun configurationAndHostEventRoundTrip() {
        val env = UiEnvironment(780, 420, true, "en-IN", true, UiInsets(4, 24, 4, 12), 1.25f)
        assertEquals(env, SdkWire.decodeEnvironment(SdkWire.encodeEnvironment(env)))
        assertEquals(UiHostEvent.OPEN_PLAYER, SdkWire.decodeHostEvent(SdkWire.encodeHostEvent(UiHostEvent.OPEN_PLAYER)))
        val reply = SdkWire.encodeReply("call.StorageRead", Reply.Value("glass"))
        assertEquals(Reply.Value("glass"), SdkWire.decodeReply<String?>(SdkCall.StorageRead("theme"), reply))
    }
    @Test fun appearanceAndFloatingChromeRoundTrip() {
        val env = UiEnvironment(800, 600, true, "hi-IN", false, presentation = UiPresentation(
            player = UiPlayerLayout.VINYL, mini = UiMiniLayout.ARTWORK, lyricSize = 32,
            lyricArtworkHighlight = true, showTranslation = true))
        assertEquals(env, SdkWire.decodeEnvironment(SdkWire.encodeEnvironment(env)))
        val doc = UiDocument(4, UiNode("root", UiKind.COLUMN, children = listOf(
            UiNode("word", UiKind.TEXT, text = "sample", timedWords = listOf(UiTimedWord(0, 6, 0, 1000)),
                wordArtworkHighlight = true),
            UiNode("vinyl", UiKind.VINYL, style = UiStyle(widthDp = 240, heightDp = 240), value = .4f, events = setOf(UiEventKind.CHANGE)))),
            backdrop = UiBackdrop.ARTWORK_FLUID, floating = UiFloatingChrome(navigation =
                UiNode("nav", UiKind.ROW, style = UiStyle(heightDp = 56, backgroundRole = UiColorRole.ACCENT))),
            transition = UiScreenTransition.SLIDE)
        assertEquals(doc, SdkWire.decodeDocument(SdkWire.encodeDocument(doc)))
        assertTrue(UiValidation.valid(doc))
    }
}
