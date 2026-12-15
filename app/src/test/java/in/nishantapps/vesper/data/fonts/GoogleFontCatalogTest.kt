package `in`.nishantapps.vesper.data.fonts

import org.junit.Assert.*
import org.junit.Test

class GoogleFontCatalogTest {
    private val revision="a".repeat(40)
    @Test fun includesOpenSourceBrandCollectionsAndRejectsInvalidEntries() {
        val raw="""{"familyMetadataList":[{"family":"Noto Sans","isOpenSource":true,"isBrandFont":true},{"family":"Inter","isOpenSource":true},{"family":"Inter","isOpenSource":true},{"family":"Closed","isOpenSource":false},{"family":"../invalid","isOpenSource":true}]}"""
        val result=parseGoogleFontCatalog(raw,revision,1234)
        assertEquals(listOf("Inter","Noto Sans"),result.names)
        assertEquals(revision,result.revision)
        assertEquals(1234L,result.refreshedAt)
    }
    @Test fun parsesPinnedHeadAndRejectsUnexpectedRefs() {
        val head=revision+" HEAD"+0.toChar()+"multi_ack symref=HEAD:refs/heads/main\n"
        val packet="001e# service=git-upload-pack\n0000"+"%04x".format(head.length+4)+head
        assertEquals(revision,parseFontRepositoryHead(packet))
        assertTrue(runCatching{parseFontRepositoryHead(packet.replace("refs/heads/main","refs/heads/test"))}.isFailure)
        assertTrue(runCatching{parseFontRepositoryHead(packet.take(50))}.isFailure)
    }
    @Test fun cacheExpiresAndInvalidSnapshotsAreRejected() {
        val c=FontCatalog(revision,listOf("Inter"),1000)
        assertTrue(fontCatalogFresh(c,2000))
        assertFalse(fontCatalogFresh(c,1000+86400000L))
        assertFalse(fontCatalogFresh(c,999))
        assertFalse(fontCatalogFresh(c.copy(refreshedAt=0),2000))
        assertTrue(runCatching{decodeFontCatalog("""{"revision":"$revision","families":["../bad"]}""")}.isFailure)
    }
}
