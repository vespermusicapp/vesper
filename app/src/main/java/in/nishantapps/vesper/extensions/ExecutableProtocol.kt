package `in`.nishantapps.vesper.extensions

import org.json.JSONObject

internal data class ExtensionNode(
    val type: String, val text: String, val event: String?, val children: List<ExtensionNode>,
    val padding: Int, val gap: Int, val radius: Int, val size: Int, val height: Int,
    val bold: Boolean, val secondary: Boolean, val background: String?,
    val value: Float, val max: Float, val enabled: Boolean, val selected: Boolean,
    val width: Int = 0, val color: String? = null, val icon: String? = null,
    val artworkKey: String? = null, val maxLines: Int = 0, val align: String? = null,
    val customChrome: Boolean = false
)
internal data class ExtensionCommand(val action: String, val argument: Any?)
internal data class ExtensionFrame(val root: ExtensionNode, val commands: List<ExtensionCommand>)

internal object ExecutableProtocol {
    private val types = setOf("column","row","box","text","button","slider","artwork","spacer","divider","input","lyrics","hscroll","dock")
    private val events = Regex("[a-zA-Z0-9_.:-]{1,96}")
    fun parse(raw: String, mayCommand: Boolean): ExtensionFrame {
        require(raw.length <= ExtensionRuntime.MAX_RESULT_BYTES)
        val frame = boundedObject(raw, 32)
        var count = 0
        val seen = mutableSetOf<String>()
        fun node(o: JSONObject, depth: Int): ExtensionNode {
            require(depth <= 12 && ++count <= 240)
            val type = o.getString("type").also { require(it in types) }
            val text = (o.opt("text") as? String ?: "").take(600)
            val event = (o.opt("event") as? String)?.also { require(events.matches(it) && seen.add(it)) }
            val arr = o.optJSONArray("children")
            require((arr?.length() ?: 0) <= 60)
            val children = if (arr == null) emptyList() else (0 until arr.length()).map { node(arr.getJSONObject(it), depth + 1) }
            require(children.isEmpty() || type in setOf("column","row","box","hscroll","dock"))
            fun number(k: String, default: Int, range: IntRange) = o.optInt(k, default).coerceIn(range)
            val max = o.optDouble("max",1.0).takeIf { it.isFinite() && it > 0 }?.coerceAtMost(86400000.0)?.toFloat() ?: 1f
            val value = o.optDouble("value",0.0).takeIf { it.isFinite() }?.toFloat()?.coerceIn(0f,max) ?: 0f
            val bg = (o.opt("background") as? String)?.takeIf { it == "glass" || it.matches(Regex("#[0-9a-fA-F]{6}")) }
            return ExtensionNode(type,text,event,children,number("padding",0,0..48),number("gap",8,0..40),
                number("radius",20,0..48),number("size",16,10..56),number("height",0,0..480),
                o.optBoolean("bold"),o.optBoolean("secondary"),bg,value,max,o.optBoolean("enabled",true),o.optBoolean("selected"),
                number("width",0,0..480), (o.opt("color") as? String)?.takeIf { it.matches(Regex("#[0-9a-fA-F]{6}")) },
                (o.opt("icon") as? String)?.take(32), (o.opt("artworkKey") as? String)?.take(96),
                number("maxLines",0,0..10), (o.opt("align") as? String)?.takeIf { it in setOf("start","center","end") },
                depth == 0 && o.optBoolean("customChrome"))
        }
        val root = node(frame.getJSONObject("root"),0)
        val commands = frame.optJSONArray("commands")
        require((commands?.length() ?: 0) <= 4 && (mayCommand || (commands?.length() ?: 0) == 0))
        val result = if (commands == null) emptyList() else (0 until commands.length()).map {
            val c = commands.getJSONObject(it)
            val action = c.getString("action").also { name -> require(name.length <= 64) }
            val argument = c.opt("argument")
            require(argument == null || argument == JSONObject.NULL || argument is Number || argument is String && argument.length <= 256)
            ExtensionCommand(action, argument)
        }
        return ExtensionFrame(root,result)
    }
}
