package vesper.core

import org.junit.Assert.*
import org.junit.Test

class SvgIconParserTest {
    private fun svg(content: String) = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">$content</svg>"""
    private fun parse(content: String) = SvgIconParser.parse(svg(content).encodeToByteArray())
    private fun rejects(source: String) = assertTrue(runCatching {
        SvgIconParser.parse(source.encodeToByteArray())
    }.isFailure)

    @Test fun supportsPaintGeometryAndGroupTransforms() {
        val icon = parse("""<g transform="translate(2 3)" fill="none" stroke="currentColor" stroke-linecap="round">
            <path d="M2 2 L12 12 a2 2 0 0 1 2 2"/>
            <rect width="8" height="9" rx="2" fill="#28aabb80"/>
            <circle cx="5" cy="6" r="2"/>
            <ellipse cx="8" cy="8" rx="3" ry="2"/>
            <polygon points="0,0 1,2 2,0"/>
            <polyline points="1,1 2,2 3,1"/>
            <line x1="1" y1="2" x2="3" y2="4"/>
            </g>""")
        assertEquals(7, icon.shapes.size)
        val first = icon.shapes.first()
        assertEquals(SvgIconParser.Paint.None, first.fill)
        assertEquals(SvgIconParser.Paint.CurrentColor, first.stroke)
        assertEquals(SvgIconParser.Cap.ROUND, first.cap)
        assertEquals(2f, first.matrix.e, 0f)
        assertEquals(3f, first.matrix.f, 0f)
        assertEquals(SvgIconParser.Paint.Solid(0x8028aabb.toInt()), icon.shapes[1].fill)
        assertEquals(24f, icon.width, 0f)
    }

    @Test fun rejectsExecutableExternalAndMalformedInput() {
        listOf(
            """<script>bad</script>""",
            """<image href="https://example.invalid/x.png"/>""",
            """<path d="M0 0" fill="url(#a)"/>""",
            """<path d="M0 0" style="fill:red"/>""",
            """<path d="M0 0" onclick="bad()"/>""",
            """<path d="M0 0"><animate attributeName="d"/></path>""",
            """<path d="M0 0 L"/>""",
            """<path d="M0 0 A2 2 0 2 1 4 4"/>""",
            """<path d="M0 0 H1e9"/>""",
            """<g transform="scale(1000)"><path d="M0 0"/></g>""",
            /* Shape count and depth limits. */
            "<path d=\"M0 0\"/>".repeat(65),
            "<g>".repeat(13) + """<path d="M0 0"/>""" + "</g>".repeat(13),
            """<path d="M0 0 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 L1 1 "/>"""
        ).forEach { rejects(svg(it)) }
        rejects("""<!DOCTYPE svg [<!ENTITY external SYSTEM "file:///private">]>""" + svg("&external;"))
        rejects(svg("""<path d="M0 0"/><!-- not accepted -->"""))
        rejects(" ".repeat(SvgIconParser.MAX_BYTES + 1))
    }
}
