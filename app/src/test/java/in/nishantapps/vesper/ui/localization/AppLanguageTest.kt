package `in`.nishantapps.vesper.ui.localization

import org.junit.Assert.*
import org.junit.Test

class AppLanguageTest {
    @Test fun supportedRegionalTagsResolveToTheirLanguage() {
        assertEquals(AppLanguage.HINDI,AppLanguage.fromTag("hi-IN"))
        assertEquals(AppLanguage.MARATHI,AppLanguage.fromTag("mr-IN"))
        assertEquals(AppLanguage.SPANISH,AppLanguage.fromTag("es-MX"))
        assertEquals(AppLanguage.ENGLISH,AppLanguage.fromTag("en-GB"))
    }
    @Test fun emptyAndUnknownTagsUseSystemDefault() {
        assertEquals(AppLanguage.SYSTEM,AppLanguage.fromTag(""))
        assertEquals(AppLanguage.SYSTEM,AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SYSTEM,AppLanguage.fromTag("zz"))
    }
    @Test fun resourceLookupDoesNotModifyUnknownText() {
        assertNotNull(uiStringId("Settings"))
        assertNotNull(uiStringId("App language"))
        assertNull(uiStringId("Unknown music title"))
    }
}
