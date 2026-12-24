package `in`.nishantapps.vesper.playback.video

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class VideoCandidateRaceTest {
    @Test fun secondCandidateCanWinWhileFirstIsStillDecoding()=runBlocking {
        val firstStarted=CompletableDeferred<Unit>()
        var firstCancelled=false
        val result=withTimeout(1_000L) {
            firstVerifiedCandidate(listOf(1,2)){rank->
                if(rank==1) {
                    firstStarted.complete(Unit)
                    try {awaitCancellation()} finally {firstCancelled=true}
                } else {
                    firstStarted.await()
                    "verified"
                }
            }
        }
        assertEquals("verified",result)
        assertTrue(firstCancelled)
    }

    @Test fun aRejectedCandidateDoesNotCancelTheOtherCandidate()=runBlocking {
        val rejected=CompletableDeferred<Unit>()
        val result=withTimeout(1_000L) {
            firstVerifiedCandidate(listOf(1,2)){rank->
                if(rank==1){rejected.complete(Unit);null}
                else {rejected.await();"verified"}
            }
        }
        assertEquals("verified",result)
    }

    @Test fun allRejectedFallsBackAndOnlyTwoCandidatesAreStarted()=runBlocking {
        val attempted=mutableListOf<Int>()
        val result=firstVerifiedCandidate<Int,String>(listOf(1,2,3)){rank->
            attempted.add(rank)
            null
        }
        assertNull(result)
        assertEquals(listOf(1,2),attempted.sorted())
    }
}
