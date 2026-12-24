package `in`.nishantapps.vesper.ui.localization

import `in`.nishantapps.vesper.R

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

internal enum class AppLanguage(val tag:String,val nativeNameRes:Int) {
    SYSTEM("",R.string.ui_system_default),
    ENGLISH("en",R.string.ui_english),
    HINDI("hi",R.string.ui_symbol_070a4428c),
    MARATHI("mr",R.string.ui_symbol_3e6565e8f),
    SPANISH("es",R.string.ui_espanol);
    val nativeName:String get()=appText(nativeNameRes)


    companion object {
        fun fromTag(tag:String?):AppLanguage {
            if(tag.isNullOrBlank())return SYSTEM
            val language=Locale.forLanguageTag(tag).language
            return entries.firstOrNull{it.tag==language} ?: SYSTEM
        }
    }
}

internal object AppLanguages {
    private fun prefs(context:Context)=context.getSharedPreferences("app_language",Context.MODE_PRIVATE)

    fun selected(context:Context):AppLanguage {
        val tag=if(Build.VERSION.SDK_INT>=33)
            context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags().substringBefore(',')
        else prefs(context).getString("locale","")
        return AppLanguage.fromTag(tag)
    }

    fun wrapLegacy(base:Context):Context {
        if(Build.VERSION.SDK_INT>=33)return base
        val choice=selected(base)
        if(choice==AppLanguage.SYSTEM)return base
        val locale=Locale.forLanguageTag(choice.tag)
        val config=Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    fun apply(activity:Activity,choice:AppLanguage) {
        if(selected(activity)==choice)return
        if(Build.VERSION.SDK_INT>=33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales=LocaleList.forLanguageTags(choice.tag)
        } else {
            if(prefs(activity).edit().putString("locale",choice.tag).commit())activity.recreate()
        }
    }
}
