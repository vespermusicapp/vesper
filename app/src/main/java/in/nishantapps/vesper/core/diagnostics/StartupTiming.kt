package `in`.nishantapps.vesper.core.diagnostics

import android.os.SystemClock
import android.util.Log
import `in`.nishantapps.vesper.BuildConfig

/** Timings only; never include account, catalogue or session data. */
internal object StartupTiming {
    private val start=SystemClock.uptimeMillis()
    fun mark(stage:String) {
        if(BuildConfig.DEBUG)Log.d("VesperStartup","stage=$stage elapsed_ms="+(SystemClock.uptimeMillis()-start))
    }
}
