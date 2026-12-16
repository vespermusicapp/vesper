package `in`.nishantapps.vesper.integrations

import org.junit.Assert.*
import org.junit.Test

class AssistantQueueTest {
    @Test fun queueIsBoundedToTwentyEntries() {
        assertEquals((50 until 70).toList(),assistantQueueRange(50,100).toList())
        assertEquals(listOf(98,99),assistantQueueRange(98,100).toList())
    }
    @Test fun invalidAndEmptyQueuesReturnNothing() {
        assertTrue(assistantQueueRange(-1,10).isEmpty())
        assertTrue(assistantQueueRange(0,0).isEmpty())
        assertTrue(assistantQueueRange(10,10).isEmpty())
    }
}
