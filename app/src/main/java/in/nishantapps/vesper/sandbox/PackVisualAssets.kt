package `in`.nishantapps.vesper.sandbox

import android.content.Context
import vesper.core.PackStoragePolicy
import vesper.core.PackStoragePort

private fun storageName(name: String): String {
    require(name in sdkUiPacks && name in catalog)
    return "sdk-pack-data-" + catalog.getValue(name)
}

/** Each exact digest has its own bounded, non-exported preferences. No paths reach the pack. */
internal fun openPackStorage(context: Context, name: String): PackStoragePort {
    val prefs = context.getSharedPreferences(storageName(name), Context.MODE_PRIVATE)
    return object : PackStoragePort {
        override fun snapshot(): Map<String, String> = PackStoragePolicy.checked(
            prefs.all.mapValues { (_, value) -> value as String })
        override fun replace(values: Map<String, String>): Boolean {
            require(PackStoragePolicy.valid(values))
            val edit = prefs.edit().clear()
            values.forEach { (key, value) -> edit.putString(key, value) }
            edit.apply()
            return true
        }
    }
}
internal fun clearPackStorage(context: Context, name: String) {
    if (name in sdkUiPacks) context.deleteSharedPreferences(storageName(name))
}
