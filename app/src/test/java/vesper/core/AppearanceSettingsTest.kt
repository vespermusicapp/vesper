package vesper.core

import org.junit.Assert.*
import org.junit.Test
import vesper.sdk.*
import vesper.sdk.ui.UiPlayerLayout

class AppearanceSettingsTest {
    @Test fun appearanceIsPermissionGatedAndBounded() {
        val a = Action.SetAppearance(AppearancePatch(player = UiPlayerLayout.CLASSIC, lyricSize = 32))
        assertEquals(setOf(Capability.SETTINGS_EDIT), a.permissions())
        assertTrue(a.valid())
        assertFalse(Action.SetAppearance(AppearancePatch()).valid())
        assertFalse(Action.SetAppearance(AppearancePatch(lyricSize = 41)).valid())
        assertFalse(Action.SetAppearance(AppearancePatch(gradient = listOf(0x00000000))).valid())
        assertFalse(Action.SetAppearance(AppearancePatch(angle = -1)).valid())
        assertEquals(setOf(Capability.SETTINGS_EDIT), Action.SetEnginePreferences(EnginePatch(dataSaver = true)).permissions())
        assertFalse(Action.SetEnginePreferences(EnginePatch()).valid())
        assertTrue(Action.SetEnginePreferences(EnginePatch(networkRecovery = false)).valid())
    }
}
