package `in`.nishantapps.vesper.extensions

import org.junit.Assert.*
import org.junit.Test

class ExtensionSpecTest {
    private val raw="""{"apiVersion":1,"id":"example.cards","name":"Example","version":"1.0.0","cards":[{"id":"hello","slot":"home","title":"Hello","components":[{"type":"button","label":"Find music","action":"search"},{"type":"divider"},{"type":"text","text":"Enjoy music"}]}],"home":{"moveToTop":["recent"],"hide":["moods"]}}"""
    private fun item(enabled:Boolean=false)=InstalledExtension(ExtensionCodec.parse(raw),raw,enabled)
    private fun rejects(s:String) { assertTrue(runCatching{ExtensionCodec.parse(s)}.isFailure) }
    @Test fun parsesJsModuleAndPlainJson() {
        assertEquals(ExtensionCodec.parse(raw),ExtensionCodec.parse("export default "+raw+";"))
        assertEquals(ExtensionAction.SEARCH,(item().spec.cards.single().components.first() as ExtensionComponent.Button).action)
        assertEquals(ExtensionSlot.HOME,item().spec.cards.single().slot)
    }
    @Test fun extensionChangesAreReversibleAndDoNotRevealHiddenShelves() {
        val recent=extensionShelfKeys.getValue("recent")
        val moods=extensionShelfKeys.getValue("moods")
        val keys=listOf("protected",moods,recent,"other")
        assertEquals(keys,extensionHomeOrder(keys,listOf(item())))
        assertEquals(listOf(recent,"protected","other"),extensionHomeOrder(keys,listOf(item(true))))
        assertEquals(listOf("protected","other"),extensionHomeOrder(listOf("protected","other"),listOf(item(true))))
        assertEquals(keys,extensionHomeOrder(keys,emptyList()))
    }
    @Test fun rejectsCodeUnsupportedOperationsAndMalformedInput() {
        rejects(raw+"; fetch('https://example.org')")
        rejects("export default (() => ({}))()")
        rejects(raw.replace("\"search\"","\"shell\""))
        rejects(raw.replace("\"home\",\"title\"","\"player\",\"title\""))
        rejects(raw.replace("\"moods\"","\"navigation\""))
        rejects(raw.replace("\"apiVersion\":1","\"apiVersion\":2"))
        rejects(raw.replace("\"apiVersion\":1","\"apiVersion\":1,\"permissions\":[\"internet\"]"))
        rejects("[".repeat(100)+"]".repeat(100))
        rejects(" ".repeat(MAX_EXTENSION_BYTES+1))
        rejects(raw.replace("Enjoy music","a".repeat(301)))
    }
    @Test fun installedStatePersistsAndDuplicatesAreRejected() {
        val first=item()
        assertFalse(first.enabled)
        assertEquals(listOf(first),ExtensionCodec.decode(ExtensionCodec.encode(listOf(first))))
        assertEquals(listOf(first.copy(enabled=true)),ExtensionCodec.decode(ExtensionCodec.encode(listOf(first.copy(enabled=true)))))
        assertTrue(runCatching{ExtensionCodec.decode(ExtensionCodec.encode(listOf(first,first)))}.isFailure)
    }
}
