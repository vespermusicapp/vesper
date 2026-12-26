package `in`.nishantapps.vesper.ui.components

import `in`.nishantapps.vesper.R
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View

internal enum class SliderHapticMode(val stored:String,val labelRes:Int,val durationMs:Long=0L,val amplitude:Int=0) {
    OFF("off",R.string.ui_off),
    SYSTEM("system",R.string.ui_system_default),
    SUBTLE("subtle",R.string.ui_slider_haptics_subtle,12L,65),
    STRONG("strong",R.string.ui_slider_haptics_strong,24L,190);

    companion object {
        fun fromStored(value:String?):SliderHapticMode=entries.firstOrNull{it.stored==value} ?: SYSTEM
    }
}

internal class SliderHapticPreferences(context:Context) {
    private val prefs=context.applicationContext.getSharedPreferences("slider_haptics",Context.MODE_PRIVATE)
    var mode:SliderHapticMode
        get()=SliderHapticMode.fromStored(prefs.getString("mode",null))
        set(value){prefs.edit().putString("mode",value.stored).apply()}
}

/** Native system feedback or a bounded one-shot motor pulse, only on interaction.
 * Custom modes never ignore the device's touch-haptics setting. */
internal class SliderHapticOutput(private val view:View) {
    private val context=view.context.applicationContext
    private val preferences=SliderHapticPreferences(context)
    @get:Suppress("DEPRECATION")
    private val vibrator:Vibrator? by lazy {
        if(Build.VERSION.SDK_INT>=31)
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun tick(discrete:Boolean,mode:SliderHapticMode=preferences.mode) {
        if(mode==SliderHapticMode.OFF || !view.isHapticFeedbackEnabled || !view.isAttachedToWindow)return
        if(mode==SliderHapticMode.SYSTEM) {
            nativeTick(discrete)
            return
        }
        // Settings may be unavailable on unusual OEM devices; prefer native
        // feedback rather than bypassing Android's policy in that case.
        val enabled=runCatching {
            Settings.System.getInt(context.contentResolver,Settings.System.HAPTIC_FEEDBACK_ENABLED,1)!=0
        }.getOrNull()
        if(enabled==false)return
        if(enabled==null || !directTick(mode))nativeTick(discrete)
    }

    private fun nativeTick(discrete:Boolean) {
        val type=if(Build.VERSION.SDK_INT>=34) {
            if(discrete)HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(type)
    }

    @Suppress("DEPRECATION")
    private fun directTick(mode:SliderHapticMode):Boolean=runCatching {
        val motor=vibrator ?: return@runCatching false
        if(!motor.hasVibrator())return@runCatching false
        val amplitude=if(motor.hasAmplitudeControl())mode.amplitude else VibrationEffect.DEFAULT_AMPLITUDE
        val effect=VibrationEffect.createOneShot(mode.durationMs,amplitude)
        if(Build.VERSION.SDK_INT>=33) {
            motor.vibrate(effect,VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build())
        } else {
            motor.vibrate(effect,AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        }
        true
    }.getOrDefault(false)
}
