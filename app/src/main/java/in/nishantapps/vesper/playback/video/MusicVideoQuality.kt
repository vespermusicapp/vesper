package `in`.nishantapps.vesper.playback.video

/** A landscape/portrait-safe quality ceiling; adaptive recovery keeps a weak link playable. */
internal enum class MusicVideoQuality(val maxDimension:Int,val startupMaxDimension:Int,val initialBandwidth:Long,
    val preferHighest:Boolean,val bufferingGraceMs:Long) {
    // Start at up to 720p, then restore the 1080p ceiling after a stable start.
    HD(1920,1280,8_000_000L,true,2_500L),
    DATA_SAVER(854,854,1_000_000L,false,0L);

    fun forceHighestAfterStartup(estimatedBitsPerSecond:Long):Boolean =
        preferHighest && estimatedBitsPerSecond>=12_000_000L

    companion object {
        fun forPlayback(dataSaver:Boolean)=if(dataSaver)DATA_SAVER else HD
    }
}


/** A small forward preload while audio is moving, but never seek a paused song forward. */
internal fun videoStartupPosition(handoff:VideoPlaybackHandoff,durationMs:Long,speed:Float):Long {
    val lead=if(handoff.playWhenReady)(600*speed.coerceIn(.5f,2f)).toLong() else 0L
    return (handoff.positionMs+lead).coerceIn(0L,(durationMs-1).coerceAtLeast(0L))
}
