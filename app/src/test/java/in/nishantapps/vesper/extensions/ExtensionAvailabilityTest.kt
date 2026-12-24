package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.core.model.FeatureFlags
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test

class ExtensionAvailabilityTest {
    @Test fun disabledBuildRejectsExtensionEntryPointsWithoutConnectingToSandbox() {
        assumeFalse(FeatureFlags.EXTENSIONS)
        assertFalse(ExtensionRuntime.isSupported())
        assertTrue(runCatching { requireExtensionsEnabled() }.exceptionOrNull() is IllegalStateException)
    }
}
