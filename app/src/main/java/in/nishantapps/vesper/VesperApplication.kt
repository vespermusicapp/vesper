package `in`.nishantapps.vesper

import `in`.nishantapps.vesper.core.diagnostics.*

import android.app.Application

class VesperApplication : Application() {
    internal val mcp by lazy { `in`.nishantapps.vesper.integration.mcp.McpConnect(this) }

    override fun onCreate() {
        super.onCreate()
        // Never initialize account, network or storage services in an isolated UI worker.
        if (android.os.Build.VERSION.SDK_INT >= 28 && android.os.Process.isIsolated()) return
        `in`.nishantapps.vesper.ui.localization.AppTextResources.install(this)
        StartupTiming.mark("application_create")
        ErrorReporter.install(this)
        `in`.nishantapps.vesper.data.session.VesperSession.install(this)
        `in`.nishantapps.vesper.widget.WidgetUpdates.initialize(this)
        `in`.nishantapps.vesper.data.downloads.QualityCatalog.init(this)
        // Reclaim files left by the retired experimental lyrics engine.
        val retired=listOf("lyrics-en-20m-v1","lyrics-en-install","lyrics-en-download","lyric-ai-cache")
            .map { java.io.File(noBackupFilesDir,it) }
            .filter { it.exists() }
        if(retired.isNotEmpty()) Thread({
            retired.forEach { runCatching { it.deleteRecursively() } }
        },"lyrics-storage-cleanup").start()
        deleteSharedPreferences("lyric_sync")
        StartupTiming.mark("application_ready")
    }
}

/** Development-only diagnostics. Never serialize messages, URLs, IDs, cookies or request data. */
