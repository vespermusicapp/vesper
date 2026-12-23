package `in`.nishantapps.vesper.playback

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class NetworkRecoveryTest {
    @Test fun onlyKnownNetworkFailuresAreRetried() {
        for(error in listOf(MediaTransientFailure(),IOException(SocketTimeoutException()),
            UnknownHostException(),MediaHttpFailure(408),MediaHttpFailure(503),
            AuthorizedFlacFailure("read_failed")))
            assertEquals(RecoveryFailure.TRANSIENT,recoveryFailure(error))
        for(code in listOf(400,401,404,416,429,451))
            assertEquals(RecoveryFailure.TERMINAL,recoveryFailure(MediaHttpFailure(code)))
        assertEquals(RecoveryFailure.TERMINAL,recoveryFailure(RemoteAudioUnavailable("Unavailable")))
        assertEquals(RecoveryFailure.TERMINAL,recoveryFailure(SSLException("TLS")))
        assertEquals(RecoveryFailure.TERMINAL,recoveryFailure(IOException("Unknown")))
        assertEquals(RecoveryFailure.TERMINAL,recoveryFailure(AuthorizedFlacFailure("representation_changed")))
        assertEquals(RecoveryFailure.TERMINAL,recoveryFailure(AuthorizedFlacFailure("http_401_monochrome")))
        assertEquals(RecoveryFailure.EXPIRED_MEDIA,recoveryFailure(MediaHttpFailure(403)))
        assertEquals(RecoveryFailure.EXPIRED_MEDIA,recoveryFailure(MediaHttpFailure(410)))
    }
    @Test fun explicitFormatErrorsMayUseAnotherRendition() {
        for(code in listOf(androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED)) {
            val error=object:androidx.media3.common.PlaybackException("fixture",null,code,android.os.Bundle.EMPTY,0L){}
            assertEquals(RecoveryFailure.MEDIA_FORMAT,recoveryFailure(error))
        }
    }
    @Test fun boundedBackoffDoesNotResetOnRepeatedFailure() {
        val b=NetworkRetryBudget()
        val kind=RecoveryFailure.TRANSIENT
        assertEquals(2000L,b.plan(kind,1000))
        assertTrue(b.consume(kind,2000))
        assertEquals(5000L,b.plan(kind,2000))
        assertTrue(b.consume(kind,5000))
        assertEquals(13000L,b.plan(kind,5000))
        assertTrue(b.consume(kind,13000))
        assertNull(b.plan(kind,14000))
        assertFalse(b.consume(kind,14000))
    }
    @Test fun offlineWaitingDoesNotConsumeAttemptsAndExpires() {
        val b=NetworkRetryBudget()
        assertEquals(2000L,b.plan(RecoveryFailure.TRANSIENT,1000))
        assertEquals(0,b.attempts)
        assertEquals(121000L,b.deadline)
        assertFalse(b.consume(RecoveryFailure.TRANSIENT,121000))
        assertNull(b.plan(RecoveryFailure.TRANSIENT,121001))
    }
    @Test fun expiredMediaRefreshIsOneTimeOnly() {
        val b=NetworkRetryBudget()
        assertNotNull(b.plan(RecoveryFailure.EXPIRED_MEDIA,1000))
        assertTrue(b.consume(RecoveryFailure.EXPIRED_MEDIA,2000))
        assertNull(b.plan(RecoveryFailure.EXPIRED_MEDIA,2001))
        assertNotNull(b.plan(RecoveryFailure.TRANSIENT,2001))
    }
    @Test fun sustainedPlayingResetsBudgetButShortPlaybackDoesNot() {
        val b=NetworkRetryBudget()
        b.plan(RecoveryFailure.TRANSIENT,1000)
        b.consume(RecoveryFailure.TRANSIENT,2000)
        b.playback(true,5000)
        b.playback(false,34000)
        assertEquals(1,b.attempts)
        b.playback(true,35000)
        b.playback(true,65000)
        assertEquals(0,b.attempts)
        assertEquals(0L,b.deadline)
    }
}
