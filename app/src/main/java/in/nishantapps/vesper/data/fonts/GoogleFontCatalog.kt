package `in`.nishantapps.vesper.data.fonts

import org.json.JSONObject
import java.util.Locale

internal data class FontCatalog(val revision:String,val names:List<String>,val refreshedAt:Long=0)

internal fun decodeFontCatalog(raw:String):FontCatalog {
    val json=JSONObject(raw)
    val revision=json.getString("revision")
    require(revision.matches(Regex("[a-f0-9]{40}")))
    val list=json.getJSONArray("families")
    require(list.length() in 1..10000)
    val names=(0 until list.length()).map{list.getString(it)}
    require(names.all{runCatching{fontSlug(it)}.isSuccess})
    require(names.distinct().size==names.size)
    return FontCatalog(revision,names.sortedBy{it.lowercase(Locale.ROOT)},json.optLong("refreshedAt",0))
}

internal fun parseGoogleFontCatalog(raw:String,revision:String,now:Long):FontCatalog {
    require(revision.matches(Regex("[a-f0-9]{40}")))
    val list=JSONObject(raw).getJSONArray("familyMetadataList")
    require(list.length() in 1..10000)
    // Brand collections include many open-source Noto script families. Do not exclude them.
    val names=(0 until list.length()).mapNotNull{index->
        val family=list.getJSONObject(index)
        if(!family.optBoolean("isOpenSource",false))null
        else family.optString("family").takeIf{runCatching{fontSlug(it)}.isSuccess}
    }.distinct().sortedBy{it.lowercase(Locale.ROOT)}
    require(names.isNotEmpty())
    return FontCatalog(revision,names,now)
}

/** Git's read-only ref advertisement: consume only the leading HEAD packet. */
internal fun parseFontRepositoryHead(raw:String):String {
    val prefix="001e# service=git-upload-pack\n0000"
    require(raw.startsWith(prefix))
    val packet=raw.removePrefix(prefix)
    require(packet.length>=50)
    val length=packet.take(4).toIntOrNull(16) ?: error("Invalid ref packet")
    require(length in 50..4096 && packet.length>=length)
    val head=packet.substring(4,length)
    val match=Regex("""^([a-f0-9]{40}) HEAD\x00""").find(head) ?: error("Repository HEAD unavailable")
    require(head.contains("symref=HEAD:refs/heads/main"))
    return match.groupValues[1]
}

internal fun fontCatalogFresh(catalog:FontCatalog,now:Long):Boolean =
    catalog.refreshedAt>0 && now-catalog.refreshedAt in 0 until 24L*60*60*1000
