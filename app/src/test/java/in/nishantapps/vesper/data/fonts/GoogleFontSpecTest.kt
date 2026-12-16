package `in`.nishantapps.vesper.data.fonts

import org.junit.Assert.*
import org.junit.Test

class GoogleFontSpecTest {
    private val revision="a".repeat(40)
    private val metadata="""
name: "Example Font"
license: "OFL"
fonts {
  name: "Example Font"
  style: "normal"
  weight: 400
  filename: "Example[opsz,wght].ttf"
}
fonts {
  style: "italic"
  weight: 400
  filename: "Example-Italic[wght].ttf"
}
axes {
  tag: "wght"
  min_value: 100.0
  max_value: 900.0
}
""".trimIndent()
    private fun review()=parseFontMetadata("Example Font",revision,"ofl",metadata,"Test license")
    @Test fun variableFontAndWeightRangeArePreserved() {
        val r=review()
        assertEquals(listOf(FontFaceSpec("Example[opsz,wght].ttf",400)),r.faces)
        assertEquals(100..900,r.variableWeights)
        assertEquals("examplefont",fontSlug(r.family))
    }
    @Test fun unsafeOrUnlicensedFontIsRejected() {
        assertFalse(fontFilenameValid("../example.ttf"))
        assertFalse(fontFilenameValid("https://example.org/x.ttf"))
        assertFalse(fontFilenameValid("example.woff2"))
        assertTrue(runCatching{parseFontMetadata("Example Font",revision,"ofl",metadata,"")}.isFailure)
        assertTrue(runCatching{parseFontMetadata("Other",revision,"ofl",metadata,"Test license")}.isFailure)
        assertTrue(runCatching{parseFontMetadata("Example Font",revision,"apache",metadata,"Test license")}.isFailure)
        assertTrue(runCatching{parseFontMetadata("Example Font",revision,"ofl",metadata.replace("Example[opsz,wght].ttf","../example.ttf"),"Test license")}.isFailure)
    }
    @Test fun missingOrChangedLicenseAcceptanceFails() {
        val r=review()
        validateFontConsent(r,r.licenseHash,revision)
        assertTrue(runCatching{validateFontConsent(r,"",revision)}.isFailure)
        assertTrue(runCatching{validateFontConsent(r.copy(licenseText="Changed license"),r.licenseHash,revision)}.isFailure)
        assertTrue(runCatching{validateFontConsent(r,r.licenseHash,"b".repeat(40))}.isFailure)
    }
    @Test fun staticFacesSelectNearestAvailableWeights() {
        val m="""
name: "Example Font"
license: "OFL"
fonts {
  style: "normal"
  weight: 400
  filename: "Example-Regular.ttf"
}
fonts {
  style: "normal"
  weight: 700
  filename: "Example-Bold.ttf"
}
""".trimIndent()
        val r=parseFontMetadata("Example Font",revision,"ofl",m,"Test license")
        assertEquals(listOf(400,700),r.faces.map{it.weight})
        assertNull(r.variableWeights)
    }
}
