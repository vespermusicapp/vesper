package `in`.nishantapps.vesper.ui.settings

import org.junit.Assert.*
import org.junit.Test

class SettingsCategoryTest {
    @Test fun emptySearchListsEveryCategoryInDirectoryOrder() {
        assertEquals(SettingsCategory.entries.filter { it != SettingsCategory.EXTENSIONS && settingsParent(it)==null },
            matchingSettingsCategories("  ", extensionsEnabled = false))
        assertEquals(SettingsCategory.entries.filter { settingsParent(it)==null }, matchingSettingsCategories("  ", extensionsEnabled = true))
    }
    @Test fun appearanceEditorsAreDedicatedNestedDestinations() {
        val routes=mapOf("App language" to SettingsCategory.APP_LANGUAGE,
            "App font" to SettingsCategory.APP_FONT,"Player layout" to SettingsCategory.PLAYER_LAYOUT,
            "Mini-player style" to SettingsCategory.MINI_PLAYER_STYLE,
            "Lyrics appearance" to SettingsCategory.LYRICS_APPEARANCE,
            "Background" to SettingsCategory.BACKGROUND,"Player settings" to SettingsCategory.PLAYER_SETTINGS)
        for((route,category) in routes) {
            assertEquals(category,settingsDestinationForRoute(route))
            assertEquals(SettingsCategory.APPEARANCE,settingsParent(category))
            assertFalse(category in matchingSettingsCategories(""))
        }
        assertNull(settingsDestinationForRoute("Playback quality"))
        assertNull(settingsDestinationForRoute("Cast"))
        assertTrue(settingsPageOwnsScroll(SettingsCategory.APP_LANGUAGE))
        assertTrue(settingsPageOwnsScroll(SettingsCategory.APP_FONT))
        assertFalse(settingsPageOwnsScroll(SettingsCategory.PLAYER_SETTINGS))
    }
    @Test fun managementPagesHaveTheirCorrectParents() {
        assertEquals(SettingsCategory.ACCOUNT,settingsParent(SettingsCategory.YOUTUBE_ACCOUNT))
        assertEquals(SettingsCategory.STORAGE,settingsParent(SettingsCategory.DOWNLOADS))
        assertEquals(SettingsCategory.LIBRARY,settingsParent(SettingsCategory.INSIGHTS))
        assertEquals(SettingsCategory.ABOUT,settingsParent(SettingsCategory.SOFTWARE_UPDATE))
        assertEquals(SettingsCategory.ABOUT,settingsParent(SettingsCategory.CHANGELOG))
        assertEquals(SettingsCategory.ABOUT,settingsParent(SettingsCategory.FEEDBACK))
        assertEquals(SettingsCategory.EXTENSIONS,settingsParent(SettingsCategory.MANAGE_EXTENSIONS))
    }
    @Test fun equalizerIsNestedBelowPlayback() {
        assertEquals(SettingsCategory.PLAYBACK,settingsParent(SettingsCategory.EQUALIZER))
        assertNull(settingsParent(SettingsCategory.PLAYBACK))
        assertFalse(SettingsCategory.EQUALIZER in matchingSettingsCategories(""))
    }
    @Test fun integrationsAreNestedBelowAccount() {
        assertEquals(SettingsCategory.ACCOUNT,settingsParent(SettingsCategory.INTEGRATIONS))
        assertEquals(SettingsCategory.INTEGRATIONS,settingsParent(SettingsCategory.DISCORD))
        assertEquals(SettingsCategory.ACCOUNT,settingsRoot(SettingsCategory.DISCORD))
        assertFalse(SettingsCategory.INTEGRATIONS in matchingSettingsCategories(""))
        assertFalse(SettingsCategory.DISCORD in matchingSettingsCategories(""))
        assertEquals(listOf(SettingsCategory.ACCOUNT),matchingSettingsCategories("discord"))
        assertEquals(listOf(SettingsCategory.ACCOUNT),matchingSettingsCategories("last.fm"))
    }
    @Test fun disabledExtensionsAreNotDiscoverableEvenBySearch() {
        assertTrue(matchingSettingsCategories("extension", extensionsEnabled = false).isEmpty())
        assertEquals(listOf(SettingsCategory.EXTENSIONS), matchingSettingsCategories("extension", extensionsEnabled = true))
    }
    @Test fun searchesActualSettingNamesIgnoringCase() {
        assertEquals(listOf(SettingsCategory.PLAYBACK),matchingSettingsCategories("  CrossFADE "))
        assertEquals(listOf(SettingsCategory.PLAYBACK),matchingSettingsCategories("equalizer"))
        assertEquals(listOf(SettingsCategory.STORAGE),matchingSettingsCategories("smart downloads"))
        assertEquals(listOf(SettingsCategory.CUSTOMIZATION),matchingSettingsCategories("double-tap artwork"))
        assertEquals(listOf(SettingsCategory.APPEARANCE),matchingSettingsCategories("lyrics blur"))
    }
    @Test fun localizedCategorySearch() {
        assertEquals(listOf(SettingsCategory.APPEARANCE),matchingSettingsCategories("भाषा",mapOf(SettingsCategory.APPEARANCE to "ऐप की भाषा")))
        assertEquals(listOf(SettingsCategory.APPEARANCE),matchingSettingsCategories("language"))
    }
    @Test fun unmatchedQueryDoesNotShowUnrelatedCategories() {
        assertTrue(matchingSettingsCategories("appfunctions").isEmpty())
        assertTrue(matchingSettingsCategories("nonexistentxyz").isEmpty())
        assertTrue(matchingSettingsCategories("crossfade extension").isEmpty())
    }
    @Test fun wideSettingsKeepCompactSidebarAndUsableDetailWidth() {
        assertFalse(useSettingsPanels(360f))
        assertFalse(useSettingsPanels(699f))
        for(width in listOf(700f,840f,1024f,1600f)){
            assertTrue(useSettingsPanels(width))
            val sidebar=settingsSidebarWidth(width)
            assertTrue(sidebar in 224f..280f)
            assertTrue(width-sidebar-48f>=400f)
        }
    }
    @Test fun keyboardAddsOnlyScrollableBottomClearance() {
        assertEquals(94f,settingsScrollBottom(82f,0f,24f),.01f)
        assertEquals(288f,settingsScrollBottom(82f,300f,24f),.01f)
        assertEquals(158f,settingsScrollBottom(146f,100f,24f),.01f)
    }
}
