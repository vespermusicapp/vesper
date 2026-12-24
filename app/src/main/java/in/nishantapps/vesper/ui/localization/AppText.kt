package `in`.nishantapps.vesper.ui.localization

import android.content.Context
import androidx.annotation.StringRes

/** Resolve resource-backed messages outside composition using the current app language.
 * Keep only the application context; never retain an Activity or a locale-specific string.
 */
internal object AppTextResources {
    @Volatile private var application:Context?=null
    fun install(context:Context){application=context.applicationContext}
    fun text(@StringRes id:Int,vararg args:Any):String {
        val context=AppLanguages.wrapLegacy(checkNotNull(application){"Application resources are not initialized"})
        return if(args.isEmpty())context.getString(id) else context.getString(id,*args)
    }
}

internal fun appText(@StringRes id:Int,vararg args:Any):String=AppTextResources.text(id,*args)
