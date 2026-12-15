package `in`.nishantapps.vesper.ui.player.share

import java.util.Locale

internal enum class ShareKind { LINK, VIDEO, INSTAGRAM_STORY }

/** A route is derived from a currently discoverable exported intent handler. */
internal data class ShareRoute(
    val packageName:String,val activityName:String,val appLabel:String,
    val activityLabel:String,val kind:ShareKind
)
internal data class ShareOption(
    val packageName:String,val activityName:String?,val label:String,val kind:ShareKind,
    val generic:Boolean
)
internal data class ShareApp(val packageName:String,val label:String,val options:List<ShareOption>)

internal fun groupShareRoutes(routes:List<ShareRoute>):List<ShareApp> =
    routes.distinctBy { Triple(it.packageName,it.activityName,it.kind) }
        .groupBy { it.packageName }.map { (pkg,entries) ->
            val app=entries.first().appLabel
            val options=entries.groupBy { it.kind }.flatMap { (kind,handlers) ->
                handlers.groupBy { route ->
                    if(kind==ShareKind.INSTAGRAM_STORY) "Stories"
                    else route.activityLabel.trim().takeUnless { it.isBlank() || it.equals(app,true) }
                        ?: if(kind==ShareKind.LINK) "Share link" else "Share music clip"
                }.map { (label,matching) ->
                    ShareOption(pkg,matching.singleOrNull()?.activityName,label,kind,
                        kind!=ShareKind.INSTAGRAM_STORY &&
                            (label=="Share link" || label=="Share music clip" || matching.size>1))
                }
            }.sortedWith(compareBy<ShareOption>({it.kind.ordinal},{it.label.lowercase(Locale.ROOT)}))
            ShareApp(pkg,app,options)
        }.sortedWith(compareBy<ShareApp>({it.label.lowercase(Locale.ROOT)},{it.packageName}))
