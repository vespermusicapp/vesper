package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.core.model.FeatureFlags

/** Reject extension entry points before touching user files or the JavaScript sandbox. */
internal fun requireExtensionsEnabled() {
    check(FeatureFlags.EXTENSIONS) { "Extensions are disabled in this build." }
}
