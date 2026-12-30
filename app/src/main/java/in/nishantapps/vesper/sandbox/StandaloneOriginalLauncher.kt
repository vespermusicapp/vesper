package `in`.nishantapps.vesper.sandbox

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import vesper.sdk.StandaloneUiProtocol as Protocol

/** Only the two reviewed, independently installed first-party APKs can be launched. */
internal fun launchStandaloneUi(context: Context, packageName: String, rememberSelection: Boolean = false): Boolean {
    if (!Protocol.isOfficialUiPackage(packageName)) return false
    return runCatching {
        val pm = context.packageManager
        val uid = pm.getPackageUid(packageName, 0)
        require(pm.checkSignatures(android.os.Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH)
        val launch = requireNotNull(pm.getLaunchIntentForPackage(packageName))
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (rememberSelection) context.getSharedPreferences("vesper-packs", Context.MODE_PRIVATE).edit()
            .putString("standalone-ui-package", packageName).remove("standalone-original")
            .remove("active").remove("starting").apply()
        true
    }.getOrDefault(false)
}

internal fun launchSelectedStandaloneUi(context: Context): Boolean {
    val prefs = context.getSharedPreferences("vesper-packs", Context.MODE_PRIVATE)
    val selected = prefs.getString("standalone-ui-package", null)
        ?: Protocol.ORIGINAL_PACKAGE.takeIf { prefs.getBoolean("standalone-original", false) }
        ?: return false
    return launchStandaloneUi(context, selected)
}
