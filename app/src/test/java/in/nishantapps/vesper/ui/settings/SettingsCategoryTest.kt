package `in`.nishantapps.vesper.ui.settings

import org.junit.Assert.*
import org.junit.Test

class SettingsCategoryTest {
    @Test fun integrationsSearchRequiresSdk() {
        assertTrue(matchingSettingsCategories("discord", discordEnabled = false).isEmpty())
        assertEquals(listOf(SettingsCategory.DISCORD), matchingSettingsCategories("discord", discordEnabled = true))
    }
    @Test fun emptySearchListsEveryCategoryInDirectoryOrder() {
        assertEquals(SettingsCategory.entries.filter { it != SettingsCategory.EXTENSIONS && it != SettingsCategory.DISCORD && it != SettingsCategory.DISCORD_DETAILS && it != SettingsCategory.LASTFM_DETAILS },
            matchingSettingsCategories("  ", extensionsEnabled = false, discordEnabled = false))
        assertEquals(SettingsCategory.entries.filter { it != SettingsCategory.DISCORD && it != SettingsCategory.DISCORD_DETAILS && it != SettingsCategory.LASTFM_DETAILS }, matchingSettingsCategories("  ", extensionsEnabled = true, discordEnabled = false))
    }
    @Test fun integrationsAreNestedAndReturnToAccount() {
        assertFalse(matchingSettingsCategories("", discordEnabled = true).contains(SettingsCategory.DISCORD))
        assertEquals(listOf(SettingsCategory.DISCORD), matchingSettingsCategories("integrations", discordEnabled = true))
        assertEquals(SettingsCategory.ACCOUNT, parentSettingsCategory(SettingsCategory.DISCORD))
        assertEquals(SettingsCategory.DISCORD, parentSettingsCategory(SettingsCategory.DISCORD_DETAILS))
        assertEquals(SettingsCategory.DISCORD, parentSettingsCategory(SettingsCategory.LASTFM_DETAILS))
        assertEquals(listOf(SettingsCategory.DISCORD), matchingSettingsCategories("last.fm", discordEnabled = true))
        assertFalse(matchingSettingsCategories("", discordEnabled = true).any { it == SettingsCategory.DISCORD_DETAILS || it == SettingsCategory.LASTFM_DETAILS })
        assertNull(parentSettingsCategory(SettingsCategory.ACCOUNT))
    }
    @Test fun disabledExtensionsAreNotDiscoverableEvenBySearch() {
        assertTrue(matchingSettingsCategories("extension", extensionsEnabled = false).isEmpty())
        assertEquals(listOf(SettingsCategory.EXTENSIONS), matchingSettingsCategories("extension", extensionsEnabled = true))
    }
    @Test fun searchesActualSettingNamesIgnoringCase() {
        assertEquals(listOf(SettingsCategory.PLAYBACK),matchingSettingsCategories("  CrossFADE "))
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
