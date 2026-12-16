package `in`.nishantapps.vesper.extensions

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal const val MAX_EXTENSION_BYTES=64*1024
internal const val MAX_EXTENSIONS=8
internal enum class ExtensionSlot { HOME, LIBRARY }
internal enum class ExtensionAction { HOME, SEARCH, LIBRARY }
internal sealed interface ExtensionComponent {
    data class Text(val text:String):ExtensionComponent
    data class Button(val label:String,val action:ExtensionAction):ExtensionComponent
    data object Divider:ExtensionComponent
}
internal data class ExtensionCard(val id:String,val slot:ExtensionSlot,val title:String,val components:List<ExtensionComponent>)
internal data class HomePatch(val moveToTop:List<String>,val hide:Set<String>)
internal data class ExtensionSpec(val id:String,val name:String,val version:String,val cards:List<ExtensionCard>,val home:HomePatch)
internal data class InstalledExtension(val spec:ExtensionSpec,val source:String,val enabled:Boolean=false)

/** Only these nonessential shelves can be changed. Navigation and core controls are never exposed. */
internal val extensionShelfKeys=mapOf(
    "recent" to "recently played|vesper-recent-history",
    "mixes" to "made for you|vesper-daily-mixes",
    "moods" to "mood sessions|",
    "collection" to "your collection|",
    "device" to "on your device|"
)

internal object ExtensionCodec {
    private val idPattern=Regex("[a-z][a-z0-9._-]{2,79}")
    private val componentId=Regex("[a-z][a-z0-9_-]{0,39}")
    private fun reject(message:String):Nothing=throw IllegalArgumentException(message)
    private fun JSONObject.only(vararg allowed:String) {
        if(keys().asSequence().any{it !in allowed})reject("Unsupported extension property.")
    }
    private fun JSONObject.text(key:String,limit:Int):String =
        (opt(key) as? String)?.trim()?.takeIf{it.isNotEmpty() && it.length<=limit && it.none{c->c.isISOControl() || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069'}}
            ?:reject("Invalid or missing "+key+".")
    private fun JSONObject.array(key:String,limit:Int):JSONArray {
        if(!has(key))return JSONArray()
        return (opt(key) as? JSONArray)?.takeIf{it.length()<=limit} ?: reject("Invalid or oversized "+key+".")
    }
    /** Bound nesting before JSON parsing; quoted brackets and escapes do not count. */
    private fun checkDepth(raw:String) {
        var depth=0;var quote=false;var escape=false
        for(c in raw) {
            if(quote) {
                if(escape)escape=false else if(c=='\\')escape=true else if(c=='"')quote=false
            } else when(c) {
                '"'->quote=true
                '\'', '#' -> reject("Use JSON-compatible double-quoted strings.")
                '{','['->{depth++;if(depth>12)reject("Extension is nested too deeply.")}
                '}',']'->{depth--;if(depth<0)reject("Invalid extension syntax.")}
            }
        }
        if(depth!=0 || quote || escape)reject("Incomplete extension document.")
    }
    private fun shelfList(o:JSONObject,key:String):List<String> {
        val a=o.array(key,extensionShelfKeys.size)
        return (0 until a.length()).map{i->
            extensionShelfKeys[a.opt(i) as? String] ?: reject("Unknown Home shelf.")
        }.distinct()
    }
    /** A restricted, JSON-compatible ES module. No JavaScript code is evaluated. */
    fun parse(input:String):ExtensionSpec {
        if(input.length>MAX_EXTENSION_BYTES || input.toByteArray(Charsets.UTF_8).size>MAX_EXTENSION_BYTES)reject("Extension exceeds 64 KiB.")
        val trimmed=input.removePrefix("\uFEFF").trim()
        val raw=if(trimmed.startsWith("export default "))trimmed.removePrefix("export default ").trim().removeSuffix(";").trim() else trimmed
        checkDepth(raw)
        val tokens=JSONTokener(raw)
        val o=tokens.nextValue() as? JSONObject ?: reject("Expected an extension object.")
        if(tokens.nextClean()!='\u0000')reject("Only a declarative object is allowed.")
        o.only("apiVersion","id","name","version","cards","home")
        if(o.opt("apiVersion") !is Number || o.optDouble("apiVersion")!=1.0)reject("Unsupported extension API version.")
        val id=o.text("id",80).takeIf(idPattern::matches) ?: reject("Invalid extension ID.")
        val name=o.text("name",60)
        val version=o.text("version",24)
        val cards=o.array("cards",6)
        val parsed=(0 until cards.length()).map { i ->
            val c=cards.optJSONObject(i) ?: reject("Invalid extension card.")
            c.only("id","slot","title","components")
            val cardId=c.text("id",40).takeIf(componentId::matches) ?: reject("Invalid card ID.")
            val slot=ExtensionSlot.entries.firstOrNull{it.name.equals(c.text("slot",12),true)} ?: reject("Unsupported UI slot.")
            val items=c.array("components",8)
            val components=(0 until items.length()).map { j ->
                val item=items.optJSONObject(j) ?: reject("Invalid component.")
                when(item.text("type",12)) {
                    "text"->{item.only("type","text");ExtensionComponent.Text(item.text("text",300))}
                    "button"->{
                        item.only("type","label","action")
                        val action=ExtensionAction.entries.firstOrNull{it.name.equals(item.text("action",12),true)} ?: reject("Unsupported action.")
                        ExtensionComponent.Button(item.text("label",48),action)
                    }
                    "divider"->{item.only("type");ExtensionComponent.Divider}
                    else->reject("Unsupported component type.")
                }
            }
            if(components.isEmpty())reject("Cards must contain components.")
            ExtensionCard(cardId,slot,c.text("title",80),components)
        }
        if(parsed.map{it.id}.distinct().size!=parsed.size)reject("Duplicate card ID.")
        val home=if(o.has("home"))o.optJSONObject("home") ?: reject("Invalid Home patch.") else JSONObject()
        home.only("moveToTop","hide")
        val patch=HomePatch(shelfList(home,"moveToTop"),shelfList(home,"hide").toSet())
        if(parsed.isEmpty() && patch.moveToTop.isEmpty() && patch.hide.isEmpty())reject("Extension has no UI changes.")
        return ExtensionSpec(id,name,version,parsed,patch)
    }

    fun encode(items:List<InstalledExtension>):String=JSONArray().apply {
        items.forEach{put(JSONObject().put("source",it.source).put("enabled",it.enabled))}
    }.toString()

    fun decode(raw:String):List<InstalledExtension> {
        require(raw.length<=MAX_EXTENSIONS*(MAX_EXTENSION_BYTES*2+100))
        val array=JSONArray(raw)
        require(array.length()<=MAX_EXTENSIONS)
        val items=(0 until array.length()).map { i->
            val row=array.getJSONObject(i)
            val source=row.getString("source")
            InstalledExtension(parse(source),source,row.optBoolean("enabled",false))
        }
        require(items.map{it.spec.id}.distinct().size==items.size)
        return items
    }
}

/** Overlay only: does not mutate the user's Home preferences. Earlier enabled extensions win order. */
internal fun extensionHomeOrder(keys:List<String>,items:List<InstalledExtension>):List<String> {
    val active=items.filter{it.enabled}
    val hidden=active.flatMap{it.spec.home.hide}.toSet()
    val remaining=keys.filterNot{it in hidden}
    val promoted=active.flatMap{it.spec.home.moveToTop}.distinct().filter{it in remaining}
    return promoted+remaining.filterNot{it in promoted}
}
