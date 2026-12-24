package `in`.nishantapps.vesper.core.model

import `in`.nishantapps.vesper.BuildConfig

/** Gates for user-facing flows. Experimental extensions are disabled in ordinary builds. */
internal object FeatureFlags {
    const val DOWNLOADS=true
    const val SLEEP_TIMER=true
    val EXTENSIONS = BuildConfig.VESPER_EXTENSIONS_ENABLED
}
