package `in`.nishantapps.vesper.extensions

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeoutException

class ExtensionRuntimeDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun executesJavaScriptWithoutBrowserDom() = runBlocking {
        assumeTrue(ExtensionRuntime.isSupported())
        assertTrue(ExtensionRuntime.smokeTest(context))
        assertEquals("42", ExtensionRuntime.evaluate(context, "String(6 * 7)"))
    }

    @Test
    fun terminatesInfiniteLoopAndRecovers() = runBlocking {
        assumeTrue(ExtensionRuntime.isSupported())
        val failure = runCatching { ExtensionRuntime.evaluate(context, "while (true) {}") }.exceptionOrNull()
        assertTrue("Expected a bounded execution timeout: $failure", failure is TimeoutException)
        assertEquals("recovered", ExtensionRuntime.evaluate(context, "'recovered'"))
    }

    @Test
    fun rejectsOversizedResultsAndRecovers() = runBlocking {
        assumeTrue(ExtensionRuntime.isSupported())
        val failure = runCatching {
            ExtensionRuntime.evaluate(context, "'x'.repeat(100000)")
        }.exceptionOrNull()
        assertTrue("Expected oversized result to be rejected", failure != null)
        assertEquals("ok", ExtensionRuntime.evaluate(context, "'ok'"))
    }

    @Test
    fun rejectsOversizedSourceBeforeStartingSandbox() = runBlocking {
        val failure = runCatching {
            ExtensionRuntime.evaluate(context, "x".repeat(ExtensionRuntime.MAX_SCRIPT_BYTES + 1))
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun stateDoesNotLeakBetweenEvaluations() = runBlocking {
        assumeTrue(ExtensionRuntime.isSupported())
        ExtensionRuntime.evaluate(context, "globalThis.privateTestValue = 42; 'ok'")
        assertEquals("undefined", ExtensionRuntime.evaluate(context, "typeof privateTestValue"))
    }
}
