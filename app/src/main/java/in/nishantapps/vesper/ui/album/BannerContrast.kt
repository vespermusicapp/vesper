package `in`.nishantapps.vesper.ui.album

internal data class BannerIconContrast(val darkGlyph:Boolean,val backingAlpha:Float)

/** Select a high-contrast foreground; busy/missing artwork gets a stronger scrim.
 * Input luminance is linear relative luminance, not RGB brightness. */
internal fun bannerIconContrast(mean:Float?,spread:Float=0f):BannerIconContrast {
    if(mean==null || !mean.isFinite())return BannerIconContrast(false,.70f)
    val dark=mean>.179f
    return BannerIconContrast(dark,if(spread>.35f).72f else .52f)
}
