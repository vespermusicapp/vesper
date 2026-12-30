package vesper.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UiArchiveTest {
    private val dex = byteArrayOf(100, 101, 120, 10, 48, 51, 53, 0)
    private fun archive(vararg items: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            items.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
    @Test fun modernArchivesAllowNamedImagesFontsAndIcons() {
        val bytes = archive("classes.dex" to dex, "assets/images/cover.png" to byteArrayOf(1),
            "assets/fonts/regular.ttf" to byteArrayOf(2), "assets/icons/custom.svg" to byteArrayOf(3))
        val content = UiArchive.parse(bytes, true)
        assertArrayEquals(dex, content.dex)
        assertEquals(setOf("assets/images/cover.png", "assets/fonts/regular.ttf", "assets/icons/custom.svg"), content.assets.keys)
        assertTrue(runCatching { UiArchive.parse(bytes, false) }.isFailure)
        assertArrayEquals(dex, UiArchive.parse(archive("classes.dex" to dex), false).dex)
    }
    @Test fun rejectsTraversalExtraDexAndOversizeInflation() {
        listOf("../other.dex", "classes2.dex", "/assets/images/x.png", "assets/images/../x.png",
            "assets/images/x.svg", "assets/icons/../x.svg", "assets/icons/x.js", "assets/fonts/a.so", "assets/images/a.png/").forEach { path ->
            assertTrue(path, runCatching { UiArchive.parse(archive("classes.dex" to dex, path to byteArrayOf(1)), true) }.isFailure)
        }
        assertTrue(runCatching { UiArchive.parse(archive("classes.dex" to dex,
            "assets/images/big.jpg" to ByteArray(UiArchive.ASSET_BYTES + 1)), true) }.isFailure)
        assertTrue(runCatching { UiArchive.parse(archive("classes.dex" to dex,
            "assets/icons/big.svg" to ByteArray(SvgIconParser.MAX_BYTES + 1)), true) }.isFailure)
        assertTrue(runCatching { UiArchive.parse(archive("classes.dex" to byteArrayOf(1)), true) }.isFailure)
    }
}
