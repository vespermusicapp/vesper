package `in`.nishantapps.vesper.sandbox

import org.junit.Assert.assertEquals
import org.junit.Test

class LabRoutesTest {
    @Test fun queueAndPlayerReturnToAlbumThenSearch() {
        val detail = listOf("Search").openLabPage("Detail")
        val stack = detail.openLabPage("Player").openLabPage("Queue")
        assertEquals(detail, stack.backInLab().backInLab())
        assertEquals(listOf("Search"), detail.backInLab())
    }

    @Test fun reopeningPlayerAvoidsBackLoop() {
        val stack = listOf("Home", "Player", "Lyrics", "Queue")
        assertEquals(listOf("Home", "Player"), stack.openLabPage("Player"))
        assertEquals(stack, stack.openLabPage("Queue"))
    }

    @Test fun libraryReplacesDetailStack() {
        assertEquals(listOf("Library"), listOf("Home", "Detail", "Queue").openLabPage("Library"))
        assertEquals(listOf("Player"), listOf("Library").backInLab())
    }
}
