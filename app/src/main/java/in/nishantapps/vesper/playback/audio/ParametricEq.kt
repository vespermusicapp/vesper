package `in`.nishantapps.vesper.playback.audio

/** Five tunable peaking filters. Q is stored in hundredths for exact round trips. */
internal data class ParametricEq(
    val enabled:Boolean=false,
    val frequencies:List<Int> = eqFrequencies,
    val qHundredths:List<Int> = List(5){100},
    val preampDb:Int=0
) {
    init {
        require(frequencies.size==5 && frequencies.all{it in 20..20000})
        require(qHundredths.size==5 && qHundredths.all{it in 30..1000})
        require(preampDb in -12..0)
    }
    fun encode()=listOf(if(enabled) "1" else "0", frequencies.joinToString(","),
        qHundredths.joinToString(","),preampDb.toString()).joinToString(";")
    companion object {
        fun decode(raw:String?):ParametricEq?=runCatching {
            if(raw==null)return ParametricEq()
            require(raw.length<=128)
            val fields=raw.split(';')
            require(fields.size==4 && fields[0] in listOf("0","1"))
            ParametricEq(fields[0]=="1",fields[1].split(',').map{it.toInt()},
                fields[2].split(',').map{it.toInt()},fields[3].toInt())
        }.getOrNull()
    }
}
