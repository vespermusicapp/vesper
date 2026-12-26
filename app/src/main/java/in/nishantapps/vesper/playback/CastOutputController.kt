package `in`.nishantapps.vesper.playback

import android.content.Context
import android.content.Intent
import android.media.MediaRouter
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class CastRouteItem(
    val id: String,
    val name: String,
    val description: String,
    val isSelected: Boolean,
    val isDefault: Boolean,
    val isRemoteOrBluetooth: Boolean,
    val volume: Int,
    val maxVolume: Int,
    internal val route: MediaRouter.RouteInfo
)

/**
 * Lightweight, zero-dependency Cast & audio output router backed by Android's
 * built-in [MediaRouter]. Discovers Chromecast/Wireless Display and audio output
 * routes without requiring proprietary Play Services binaries to compile.
 */
internal class CastOutputController(private val context: Context) {
    private val router = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as MediaRouter
    private val routeTypes = MediaRouter.ROUTE_TYPE_LIVE_AUDIO or MediaRouter.ROUTE_TYPE_LIVE_VIDEO

    private val mutableRoutes = MutableStateFlow<List<CastRouteItem>>(emptyList())
    val routes = mutableRoutes.asStateFlow()

    private val mutableActiveRoute = MutableStateFlow<CastRouteItem?>(null)
    val activeRoute = mutableActiveRoute.asStateFlow()

    private var attached = false

    private val callback = object : MediaRouter.SimpleCallback() {
        override fun onRouteAdded(r: MediaRouter, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(r: MediaRouter, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(r: MediaRouter, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteSelected(r: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteUnselected(r: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = refresh()
        override fun onRouteVolumeChanged(r: MediaRouter, info: MediaRouter.RouteInfo) = refresh()
    }

    fun start() {
        if (attached) return
        attached = true
        router.addCallback(routeTypes, callback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        refresh()
    }

    fun stop() {
        if (!attached) return
        attached = false
        runCatching { router.removeCallback(callback) }
    }

    fun refresh() {
        val defaultRoute = router.defaultRoute
        val selected = router.getSelectedRoute(routeTypes)
        val count = router.routeCount
        val items = mutableListOf<CastRouteItem>()
        for (i in 0 until count) {
            val info = router.getRouteAt(i) ?: continue
            val isDefault = info == defaultRoute
            val isSel = info == selected
            val label = info.getName(context)?.toString()?.takeIf { it.isNotBlank() } ?: continue
            val desc = info.description?.toString().orEmpty()
            val isExternal = !isDefault && (
                info.isSupportedTypes(MediaRouter.ROUTE_TYPE_LIVE_VIDEO) ||
                    info.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH ||
                    info.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_TV ||
                    info.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER ||
                    desc.contains("cast", ignoreCase = true)
            )
            items += CastRouteItem(
                id = "$i:${label}:${info.deviceType}",
                name = label,
                description = when {
                    desc.isNotBlank() -> desc
                    isDefault -> "This device"
                    info.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_TV -> "Cast / TV display"
                    info.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH -> "Bluetooth audio"
                    info.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER -> "Wireless speaker"
                    else -> "Audio output"
                },
                isSelected = isSel,
                isDefault = isDefault,
                isRemoteOrBluetooth = isExternal,
                volume = info.volume.coerceAtLeast(0),
                maxVolume = info.volumeMax.coerceAtLeast(1),
                route = info
            )
        }
        // Keep the active route and external cast/speaker routes at the top.
        val sorted = items.sortedWith(
            compareByDescending<CastRouteItem> { it.isSelected }
                .thenByDescending { it.isRemoteOrBluetooth }
                .thenBy { it.name.lowercase() }
        )
        mutableRoutes.value = sorted
        mutableActiveRoute.value = sorted.firstOrNull { it.isSelected && !it.isDefault }
    }

    fun selectRoute(item: CastRouteItem) {
        runCatching { router.selectRoute(routeTypes, item.route) }
        refresh()
    }

    fun disconnectToPhone() {
        runCatching { router.selectRoute(routeTypes, router.defaultRoute) }
        refresh()
    }

    fun setVolume(item: CastRouteItem, fraction: Float) {
        val target = (fraction.coerceIn(0f, 1f) * item.maxVolume).toInt()
        runCatching { item.route.requestSetVolume(target) }
        refresh()
    }

    fun openSystemCastSettings() {
        val intent = Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback = Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { runCatching { context.startActivity(fallback) } }
    }

    private fun MediaRouter.RouteInfo.isSupportedTypes(type: Int): Boolean =
        (supportedTypes and type) != 0
}
