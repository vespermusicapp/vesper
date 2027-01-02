package `in`.nishantapps.vesper.extensions.unified

import `in`.nishantapps.vesper.core.model.Screen
import `in`.nishantapps.vesper.core.model.SongMenuTarget
import `in`.nishantapps.vesper.core.state.RoomModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Executes scoped feature actions declared in `features.json`.
 * Never bypasses manifest permission declarations.
 */
internal object UnifiedFeatureExecutor {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    fun execute(
        pkg: UnifiedExtensionPackage,
        action: UnifiedFeatureAction,
        model: RoomModel,
        openPanel: (String) -> Unit = {}
    ) {
        val required = action.requiredCapability
        if (required != null && required !in pkg.manifest.permissions) return
        if (action.kind == "workflow") {
            action.steps.forEach { step ->
                runSingle(pkg, step.action, step.argument, model, openPanel)
            }
            return
        }
        runSingle(pkg, action.kind, action.argument, model, openPanel)
    }

    private fun runSingle(
        pkg: UnifiedExtensionPackage,
        kind: String,
        argument: Any?,
        model: RoomModel,
        openPanel: (String) -> Unit
    ) {
        val perms = pkg.manifest.permissions
        when (kind) {
            "playback.toggle" -> if ("playback.control" in perms) model.toggle()
            "playback.next" -> if ("playback.control" in perms) model.next()
            "playback.previous" -> if ("playback.control" in perms) model.previous()
            "playback.shuffle" -> if ("playback.control" in perms) model.toggleShuffle()
            "playback.repeat" -> if ("playback.control" in perms) model.toggleRepeat()
            "playback.like" -> if ("playback.control" in perms) {
                model.currentRecord?.let { r ->
                    r.tracks.getOrNull(model.trackIndex)?.let { t ->
                        model.toggleLike(SongMenuTarget(r, t).song)
                    }
                }
            }
            "playback.seek" -> if ("playback.control" in perms && model.duration > 0) {
                (argument as? Number)?.toDouble()?.takeIf { it.isFinite() }?.let {
                    model.seek((it / model.duration).coerceIn(0.0, 1.0).toFloat())
                }
            }
            "navigate" -> if ("navigation" in perms) {
                when (argument as? String) {
                    "home" -> model.navigate(Screen.HOME)
                    "search" -> model.navigate(Screen.SEARCH)
                    "library" -> model.navigate(Screen.LIBRARY)
                    "settings" -> model.navigate(Screen.SETTINGS)
                    "player" -> model.showPlayer()
                    "back" -> model.back()
                }
            }
            "panel.open" -> if ("navigation" in perms || "player.panels" in perms) {
                when (argument as? String) {
                    "queue" -> { model.loadRemotePlaybackContext(); openPanel("Queue") }
                    "quality" -> openPanel("Playback quality")
                    "settings" -> openPanel("Player settings")
                    "audio" -> openPanel("Playback settings")
                }
            }
            "search.submit" -> if ("search" in perms) {
                val query = (argument as? String)?.trim()?.take(160).orEmpty()
                if (query.isNotBlank() && model.includesYouTube) {
                    scope.launch { model.loadRemoteSearch(query, null) }
                }
            }
            "toast" -> {
                val msg = (argument as? String)?.take(140)
                if (!msg.isNullOrBlank()) model.message = msg
            }
        }
    }
}
