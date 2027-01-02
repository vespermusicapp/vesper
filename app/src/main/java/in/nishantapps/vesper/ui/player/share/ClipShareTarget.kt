package `in`.nishantapps.vesper.ui.player.share

import android.content.ComponentName

internal data class ClipShareTarget(val component:ComponentName?,val story:Boolean=false,
    val packageName:String?=component?.packageName)
