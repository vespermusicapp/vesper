package vesper.core

import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import kotlin.math.*

/** Strict, data-only SVG icon subset. No CSS, scripts, links, fonts, filters or external resources. */
object SvgIconParser {
    const val MAX_BYTES = 96 * 1024
    const val MAX_PATHS = 64
    const val MAX_COMMANDS = 1024
    private const val SVG = "http://www.w3.org/2000/svg"
    private const val COORD_LIMIT = 32768f

    sealed interface Paint {
        data object None : Paint
        data object CurrentColor : Paint
        data class Solid(val argb: Int) : Paint
    }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }
    enum class Rule { NON_ZERO, EVEN_ODD }

    /** SVG column-vector affine transform: x'=a*x+c*y+e, y'=b*x+d*y+f. */
    data class Matrix(val a: Float = 1f, val b: Float = 0f, val c: Float = 0f,
        val d: Float = 1f, val e: Float = 0f, val f: Float = 0f) {
        fun then(child: Matrix): Matrix = Matrix(
            a * child.a + c * child.b, b * child.a + d * child.b,
            a * child.c + c * child.d, b * child.c + d * child.d,
            a * child.e + c * child.f + e, b * child.e + d * child.f + f
        ).also { it.validate() }
        fun validate() {
            require(listOf(a, b, c, d).all { it.isFinite() && abs(it) <= 64f })
            require(listOf(e, f).all { it.isFinite() && abs(it) <= COORD_LIMIT })
        }
    }
    data class Shape(val path: String, val fill: Paint, val stroke: Paint, val fillAlpha: Float,
        val strokeAlpha: Float, val strokeWidth: Float, val cap: Cap, val join: Join,
        val miterLimit: Float, val rule: Rule, val matrix: Matrix)
    data class Vector(val minX: Float, val minY: Float, val width: Float, val height: Float,
        val shapes: List<Shape>, val commandCount: Int)
    private data class Style(
        val fill: Paint = Paint.Solid(0xff000000.toInt()), val stroke: Paint = Paint.None,
        val currentColor: Paint = Paint.CurrentColor,
        val fillOpacity: Float = 1f, val strokeOpacity: Float = 1f, val opacity: Float = 1f,
        val width: Float = 1f, val cap: Cap = Cap.BUTT, val join: Join = Join.MITER,
        val miter: Float = 4f, val rule: Rule = Rule.NON_ZERO, val matrix: Matrix = Matrix()
    )
    private data class Frame(val name: String, val style: Style)

    private val numberPattern = Regex("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?")
    private val pathPattern = Regex("[MmLlHhVvCcSsQqTtAaZz]|" + numberPattern.pattern)
    private val transformPattern = Regex("([a-zA-Z]+)\\s*\\(([^()]*)\\)")
    private val styleNames = setOf("fill", "stroke", "color", "fill-opacity", "stroke-opacity", "opacity",
        "stroke-width", "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "fill-rule", "transform")
    // These have no rendering effect because CSS, external IDs and lookups are not implemented.
    private val metadata = setOf("id", "class", "role", "aria-hidden", "focusable")
    private fun separator(s: String) = s.all { it.isWhitespace() || it == ',' }
    private fun number(s: String): Float {
        require(s.length <= 32 && numberPattern.matches(s))
        return s.toFloat().also { require(it.isFinite() && abs(it) <= COORD_LIMIT) }
    }
    private fun tokens(s: String, pattern: Regex, max: Int): List<String> {
        val result = ArrayList<String>()
        var offset = 0
        for (m in pattern.findAll(s)) {
            require(separator(s.substring(offset, m.range.first)) && result.size < max)
            result.add(m.value)
            offset = m.range.last + 1
        }
        require(separator(s.substring(offset)))
        return result
    }
    private fun numbers(s: String, max: Int = 512) = tokens(s, numberPattern, max).map(::number)
    private fun length(s: String): Float = number(s.trim().removeSuffix("px").trim())
    private fun alpha(s: String): Float = if (s.endsWith("%")) (number(s.dropLast(1)) / 100f).also {
        require(it in 0f..1f)
    } else number(s).also { require(it in 0f..1f) }

    /** Converts to canonical separated SVG path commands; rejects malformed/oversized grammar before native parsing. */
    private fun path(raw: String): Pair<String, Int> {
        require(raw.length in 1..MAX_BYTES)
        val t = tokens(raw, pathPattern, MAX_COMMANDS * 8)
        require(t.isNotEmpty() && t.first() in listOf("M", "m"))
        val output = StringBuilder()
        var i = 0
        var active: Char? = null
        var count = 0
        while (i < t.size) {
            if (t[i].length == 1 && t[i][0].isLetter()) active = t[i++][0]
            val c = requireNotNull(active)
            val n = when (c.uppercaseChar()) {
                'M', 'L', 'T' -> 2
                'H', 'V' -> 1
                'C' -> 6
                'S', 'Q' -> 4
                'A' -> 7
                'Z' -> 0
                else -> error("SVG command")
            }
            require(++count <= MAX_COMMANDS && i + n <= t.size)
            val args = (0 until n).map { number(t[i++]) }
            if (c.uppercaseChar() == 'A') {
                require(args[0] >= 0f && args[1] >= 0f && abs(args[2]) <= 3600f)
                require(args[3] in listOf(0f, 1f) && args[4] in listOf(0f, 1f))
            }
            output.append(c)
            args.forEach { output.append(' ').append(it) }
            output.append(' ')
            active = when (c) { 'M' -> 'L'; 'm' -> 'l'; 'Z', 'z' -> null; else -> c }
        }
        return output.toString().trim() to count
    }

    private fun paint(raw: String): Paint {
        val s = raw.trim()
        if (s == "none") return Paint.None
        if (s == "currentColor") return Paint.CurrentColor
        if (s == "transparent") return Paint.Solid(0)
        val hex = when {
            s.startsWith("#") -> s.drop(1)
            else -> when (s.lowercase()) {
                "black" -> "000000"; "white" -> "ffffff"; "red" -> "ff0000"; "green" -> "008000"
                "blue" -> "0000ff"; "gray", "grey" -> "808080"; "yellow" -> "ffff00"
                "orange" -> "ffa500"; "purple" -> "800080"; "cyan", "aqua" -> "00ffff"
                "magenta", "fuchsia" -> "ff00ff"
                else -> error("Unsupported SVG paint")
            }
        }
        require(hex.length in setOf(3, 4, 6, 8) && hex.all { it.digitToIntOrNull(16) != null })
        val rgba = if (hex.length <= 4) hex.map { "$it$it" }.joinToString("") else hex
        val rgb = rgba.take(6).toLong(16).toInt()
        val a = if (rgba.length == 8) rgba.takeLast(2).toInt(16) else 255
        return Paint.Solid((a shl 24) or rgb)
    }

    private fun transform(raw: String): Matrix {
        require(raw.length <= 1024)
        var matrix = Matrix()
        var offset = 0
        var count = 0
        for (m in transformPattern.findAll(raw)) {
            require(separator(raw.substring(offset, m.range.first)) && ++count <= 16)
            val v = numbers(m.groupValues[2], 6)
            val next = when (m.groupValues[1]) {
                "matrix" -> { require(v.size == 6); Matrix(v[0], v[1], v[2], v[3], v[4], v[5]) }
                "translate" -> { require(v.size in 1..2); Matrix(e = v[0], f = v.getOrElse(1) { 0f }) }
                "scale" -> { require(v.size in 1..2); Matrix(a = v[0], d = v.getOrElse(1) { v[0] }) }
                "rotate" -> {
                    require(v.size == 1 || v.size == 3)
                    val rad = v[0] * PI / 180
                    val cos = cos(rad).toFloat(); val sin = sin(rad).toFloat()
                    val rotate = Matrix(cos, sin, -sin, cos)
                    if (v.size == 3) Matrix(e = v[1], f = v[2]).then(rotate).then(Matrix(e = -v[1], f = -v[2]))
                    else rotate
                }
                "skewX", "skewY" -> {
                    require(v.size == 1 && abs(v[0]) < 89f)
                    val t = tan(v[0] * PI / 180).toFloat()
                    if (m.groupValues[1] == "skewX") Matrix(c = t) else Matrix(b = t)
                }
                else -> error("Unsupported SVG transform")
            }
            next.validate()
            matrix = matrix.then(next)
            offset = m.range.last + 1
        }
        require(count > 0 && separator(raw.substring(offset)))
        return matrix
    }

    private fun style(parent: Style, attrs: Map<String, String>): Style = parent.copy(
        fill = attrs["fill"]?.let(::paint) ?: parent.fill,
        stroke = attrs["stroke"]?.let(::paint) ?: parent.stroke,
        currentColor = attrs["color"]?.let(::paint)?.also { require(it != Paint.None) }
            ?.let { if (it == Paint.CurrentColor) parent.currentColor else it } ?: parent.currentColor,
        fillOpacity = attrs["fill-opacity"]?.let(::alpha) ?: parent.fillOpacity,
        strokeOpacity = attrs["stroke-opacity"]?.let(::alpha) ?: parent.strokeOpacity,
        opacity = parent.opacity * (attrs["opacity"]?.let(::alpha) ?: 1f),
        width = attrs["stroke-width"]?.let(::length)?.also { require(it in 0f..128f) } ?: parent.width,
        cap = attrs["stroke-linecap"]?.let { when (it) {
            "butt" -> Cap.BUTT; "round" -> Cap.ROUND; "square" -> Cap.SQUARE; else -> error("SVG cap")
        } } ?: parent.cap,
        join = attrs["stroke-linejoin"]?.let { when (it) {
            "miter" -> Join.MITER; "round" -> Join.ROUND; "bevel" -> Join.BEVEL; else -> error("SVG join")
        } } ?: parent.join,
        miter = attrs["stroke-miterlimit"]?.let(::number)?.also { require(it in 1f..16f) } ?: parent.miter,
        rule = attrs["fill-rule"]?.let { when (it) {
            "nonzero" -> Rule.NON_ZERO; "evenodd" -> Rule.EVEN_ODD; else -> error("SVG fill rule")
        } } ?: parent.rule,
        matrix = attrs["transform"]?.let { parent.matrix.then(transform(it)) } ?: parent.matrix
    )

    private fun shapePath(name: String, attrs: Map<String, String>): String {
        fun l(key: String, default: Float? = null) = attrs[key]?.let(::length) ?: requireNotNull(default)
        return when (name) {
            "path" -> attrs.getValue("d")
            "line" -> "M ${l("x1", 0f)} ${l("y1", 0f)} L ${l("x2", 0f)} ${l("y2", 0f)}"
            "circle", "ellipse" -> {
                val x = l("cx", 0f); val y = l("cy", 0f)
                val rx = l(if (name == "circle") "r" else "rx")
                val ry = if (name == "circle") rx else l("ry")
                require(rx > 0f && ry > 0f)
                "M ${x - rx} $y A $rx $ry 0 1 0 ${x + rx} $y A $rx $ry 0 1 0 ${x - rx} $y Z"
            }
            "rect" -> {
                val x = l("x", 0f); val y = l("y", 0f); val w = l("width"); val h = l("height")
                require(w > 0f && h > 0f)
                val rx = (attrs["rx"]?.let(::length) ?: attrs["ry"]?.let(::length) ?: 0f).coerceAtMost(w / 2)
                val ry = (attrs["ry"]?.let(::length) ?: attrs["rx"]?.let(::length) ?: 0f).coerceAtMost(h / 2)
                require(rx >= 0f && ry >= 0f)
                if (rx == 0f || ry == 0f) "M $x $y H ${x + w} V ${y + h} H $x Z"
                else "M ${x + rx} $y H ${x + w - rx} A $rx $ry 0 0 1 ${x + w} ${y + ry} " +
                    "V ${y + h - ry} A $rx $ry 0 0 1 ${x + w - rx} ${y + h} H ${x + rx} " +
                    "A $rx $ry 0 0 1 $x ${y + h - ry} V ${y + ry} A $rx $ry 0 0 1 ${x + rx} $y Z"
            }
            "polygon", "polyline" -> {
                val points = numbers(attrs.getValue("points"), 512)
                require(points.size >= 4 && points.size % 2 == 0)
                "M " + points.chunked(2).joinToString(" L ") { it.joinToString(" ") } + if (name == "polygon") " Z" else ""
            }
            else -> error("Unsupported SVG shape")
        }
    }
    private val geometry = mapOf(
        "path" to setOf("d"), "line" to setOf("x1", "y1", "x2", "y2"),
        "circle" to setOf("cx", "cy", "r"), "ellipse" to setOf("cx", "cy", "rx", "ry"),
        "rect" to setOf("x", "y", "width", "height", "rx", "ry"),
        "polygon" to setOf("points"), "polyline" to setOf("points")
    )

    fun parse(bytes: ByteArray): Vector {
        require(bytes.size in 1..MAX_BYTES)
        val source = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        // Reject DTDs, CDATA, comments and all entity references BEFORE an XML parser sees them.
        // This protects Android/JVM implementations even when an optional JAXP flag is unsupported.
        require("<!" !in source && '&' !in source && '\u0000' !in source)
        val frames = ArrayList<Frame>()
        val shapes = ArrayList<Shape>()
        var view: List<Float>? = null
        var total = 0
        var elements = 0
        val handler = object : DefaultHandler() {
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                error("External entities disabled")
            override fun processingInstruction(target: String?, data: String?) { error("SVG processing instruction") }
            override fun error(e: SAXParseException) { throw e }
            override fun fatalError(e: SAXParseException) { throw e }
            override fun startPrefixMapping(prefix: String, uri: String) {
                require(uri == SVG && (prefix.isEmpty() || prefix == "svg"))
            }
            override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                val name = localName.ifBlank { qName }
                require(uri.isEmpty() || uri == SVG)
                require(++elements <= 192 && frames.size < 12 && attributes.length <= 32)
                val parent = frames.lastOrNull()
                val attrs = linkedMapOf<String, String>()
                for (i in 0 until attributes.length) {
                    require(attributes.getURI(i).isEmpty())
                    val key = attributes.getLocalName(i).ifBlank { attributes.getQName(i) }
                    require(attrs.put(key, attributes.getValue(i)) == null)
                }
                if (parent == null) {
                    require(name == "svg" && view == null)
                    require(attrs.keys.all { it in styleNames || it in metadata ||
                        it in setOf("viewBox", "width", "height", "version", "preserveAspectRatio") })
                    attrs["version"]?.let { require(it == "1.0" || it == "1.1" || it == "2.0") }
                    attrs["preserveAspectRatio"]?.let { require(it == "xMidYMid" || it == "xMidYMid meet") }
                    val viewport = attrs["viewBox"]?.let { numbers(it, 4) }
                        ?: listOf(0f, 0f, length(attrs.getValue("width")), length(attrs.getValue("height")))
                    require(viewport.size == 4 && viewport[2] in 1f..4096f && viewport[3] in 1f..4096f)
                    require(abs(viewport[0]) <= 8192f && abs(viewport[1]) <= 8192f)
                    view = viewport
                    frames.add(Frame(name, style(Style(), attrs)))
                    return
                }
                require(parent.name == "svg" || parent.name == "g")
                if (name == "g") {
                    require(attrs.keys.all { it in styleNames || it in metadata })
                    frames.add(Frame(name, style(parent.style, attrs)))
                } else {
                    val allowed = geometry[name] ?: error("Unsupported SVG element")
                    require(attrs.keys.all { it in styleNames || it in metadata || it in allowed })
                    require(shapes.size < MAX_PATHS)
                    val s = style(parent.style, attrs)
                    val (d, count) = path(shapePath(name, attrs))
                    total += count
                    require(total <= MAX_COMMANDS)
                    fun resolved(p: Paint) = if (p == Paint.CurrentColor) s.currentColor else p
                    shapes.add(Shape(d, if (name == "line") Paint.None else resolved(s.fill),
                        resolved(s.stroke), s.fillOpacity * s.opacity, s.strokeOpacity * s.opacity,
                        s.width, s.cap, s.join, s.miter, s.rule, s.matrix))
                    frames.add(Frame(name, s))
                }
            }
            override fun endElement(uri: String, localName: String, qName: String) {
                require(frames.removeAt(frames.lastIndex).name == localName.ifBlank { qName })
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                require((start until start + length).all { ch[it].isWhitespace() })
            }
        }
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true; isValidating = false }
        val reader = factory.newSAXParser().xmlReader
        // Optional flags are defense in depth; lexical rejection and throwing entity resolver are mandatory.
        runCatching { reader.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        reader.contentHandler = handler
        reader.entityResolver = handler
        reader.errorHandler = handler
        reader.parse(InputSource(StringReader(source)))
        val v = requireNotNull(view)
        require(frames.isEmpty() && shapes.isNotEmpty())
        return Vector(v[0], v[1], v[2], v[3], shapes.toList(), total)
    }
}
