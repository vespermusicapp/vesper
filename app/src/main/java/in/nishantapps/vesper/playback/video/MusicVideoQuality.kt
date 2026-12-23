package `in`.nishantapps.vesper.playback.video

/** A landscape/portrait-safe quality ceiling; adaptive recovery keeps a weak link playable. */
internal enum class MusicVideoQuality(val maxDimension:Int,val initialBandwidth:Long,
    val preferHighest:Boolean,val bufferingGraceMs:Long) {
    HD(1920,12_000_000L,true,7_000L),
    DATA_SAVER(854,1_000_000L,false,0L);

    companion object {
        fun forPlayback(dataSaver:Boolean)=if(dataSaver)DATA_SAVER else HD
    }
}
