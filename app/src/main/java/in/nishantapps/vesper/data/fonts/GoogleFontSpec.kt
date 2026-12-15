package `in`.nishantapps.vesper.data.fonts

import java.security.MessageDigest
import java.util.Locale

internal data class FontFaceSpec(val filename:String,val weight:Int)
internal data class FontReview(
    val family:String,val revision:String,val directory:String,val licenseName:String,
    val licenseText:String,val faces:List<FontFaceSpec>,val variableWeights:IntRange?
) {
    val licenseHash get()=fontHash(licenseText.toByteArray(Charsets.UTF_8))
}

internal fun fontHash(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString(""){"%02x".format(it)}

internal fun fontSlug(family:String):String {
    require(family.matches(Regex("[A-Za-z0-9 ]{1,100}")))
    return family.lowercase(Locale.ROOT).replace(" ","").also{require(it.isNotBlank())}
}
internal fun fontFilenameValid(name:String)=name.matches(Regex("""[A-Za-z0-9_. ,\[\]-]{1,160}\.(ttf|otf)""")) &&
    !name.contains("..")

private fun field(block:String,key:String)=Regex("""(?m)^\s*${key}:\s*"([^"\r\n]+)"\s*$""").find(block)?.groupValues?.get(1)
private fun blocks(metadata:String,key:String)=Regex("""(?m)^${key}\s*\{\s*([\s\S]*?)^\}""").findAll(metadata).map{it.groupValues[1]}.toList()

internal fun parseFontMetadata(family:String,revision:String,dir:String,metadata:String,licenseText:String):FontReview {
    require(revision.matches(Regex("[a-f0-9]{40}")))
    require(dir in setOf("ofl","apache","ufl"))
    require(field(metadata,"name")==family){"Font family mismatch"}
    val license=field(metadata,"license") ?: error("License missing")
    require(license==when(dir){"ofl"->"OFL";"apache"->"APACHE2";else->"UFL"}){"Unsupported license"}
    require(licenseText.isNotBlank() && licenseText.length<=131072)
    val faces=blocks(metadata,"fonts").filter{field(it,"style")=="normal"}.mapNotNull { block ->
        val filename=field(block,"filename") ?: return@mapNotNull null
        val weight=Regex("""(?m)^\s*weight:\s*(\d+)\s*$""").find(block)?.groupValues?.get(1)?.toIntOrNull()
            ?: return@mapNotNull null
        if(fontFilenameValid(filename) && weight in 1..1000)FontFaceSpec(filename,weight) else null
    }.distinct()
    require(faces.isNotEmpty()){"No compatible normal font files"}
    val axis=blocks(metadata,"axes").firstOrNull{field(it,"tag")=="wght"}?.let { block ->
        fun number(key:String)=Regex("""(?m)^\s*${key}:\s*([0-9.]+)\s*$""").find(block)?.groupValues?.get(1)?.toDoubleOrNull()?.toInt()
        val min=number("min_value");val max=number("max_value")
        if(min!=null && max!=null && min in 1..1000 && max in min..1000) min..max else null
    }
    val variable=faces.firstOrNull{it.filename.substringAfter('[',"").substringBefore(']').split(',').contains("wght")}
    val chosen=if(variable!=null && axis!=null) listOf(variable) else
        listOf(400,500,600,700).map{w->faces.minBy{kotlin.math.abs(it.weight-w)}}.distinct()
    return FontReview(family,revision,dir,license,licenseText,chosen,axis.takeIf{variable!=null})
}


// Consent is tied to the exact reviewed license and pinned source revision.
internal fun validateFontConsent(review:FontReview,acceptedHash:String,catalogRevision:String) {
    require(acceptedHash==review.licenseHash && review.revision==catalogRevision){"License acceptance is missing or outdated"}
}
