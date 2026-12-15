package `in`.nishantapps.vesper.ui.settings

import org.junit.Assert.*
import org.junit.Test

class SettingsCategoryTest {
    @Test fun emptySearchListsEveryCategoryInDirectoryOrder() {
        assertEquals(SettingsCategory.entries.toList(),matchingSettingsCategories("  "))
    }
    @Test fun searchesActualSettingNamesIgnoringCase() {
        assertEquals(listOf(SettingsCategory.PLAYBACK),matchingSettingsCategories("  CrossFADE "))
        assertEquals(listOf(SettingsCategory.STORAGE),matchingSettingsCategories("smart downloads"))
        assertEquals(listOf(SettingsCategory.CUSTOMIZATION),matchingSettingsCategories("double-tap artwork"))
        assertEquals(listOf(SettingsCategory.INTEGRATIONS),matchingSettingsCategories("appfunctions"))
        assertEquals(listOf(SettingsCategory.APPEARANCE),matchingSettingsCategories("lyrics blur"))
    }
    @Test fun localizedCategorySearch() {
        assertEquals(listOf(SettingsCategory.APPEARANCE),matchingSettingsCategories("भाषा",mapOf(SettingsCategory.APPEARANCE to "ऐप की भाषा")))
        assertEquals(listOf(SettingsCategory.APPEARANCE),matchingSettingsCategories("language"))
    }
    @Test fun unmatchedQueryDoesNotShowUnrelatedCategories() {
        assertTrue(matchingSettingsCategories("nonexistentxyz").isEmpty())
        assertTrue(matchingSettingsCategories("crossfade extension").isEmpty())
    }
}
