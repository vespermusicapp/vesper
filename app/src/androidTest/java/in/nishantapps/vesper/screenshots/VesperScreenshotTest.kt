package `in`.nishantapps.vesper.screenshots

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import `in`.nishantapps.vesper.MainActivity
import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.fixtures.IsolatedLibraryFixture
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import tools.fastlane.screengrab.Screengrab
import tools.fastlane.screengrab.UiAutomatorScreenshotStrategy
import tools.fastlane.screengrab.locale.LocaleTestRule

/** Screenshots are captured from the real production Compose UI, not mockups.
 * Never run on the standard app package or populate a real music library. */
class VesperScreenshotTest {
    @Rule @JvmField val localeTestRule=LocaleTestRule()
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrument.targetContext
    private val automation get()=instrument.uiAutomation
    private fun find(root:AccessibilityNodeInfo?,label:String,clickable:Boolean=false,selected:Boolean?=null):AccessibilityNodeInfo? {
        if(root==null)return null
        val match=root.isVisibleToUser && (root.text?.toString()==label || root.contentDescription?.toString()==label || root.viewIdResourceName==label) &&
            (!clickable || root.isClickable) && (selected==null || root.isSelected==selected)
        if(match)return root
        for(i in 0 until root.childCount)find(root.getChild(i),label,clickable,selected)?.let{return it}
        return null
    }
    private fun await(label:String,clickable:Boolean=false,selected:Boolean?=null):AccessibilityNodeInfo {
        val deadline=SystemClock.elapsedRealtime()+45000
        while(SystemClock.elapsedRealtime()<deadline) {
            find(automation.rootInActiveWindow,label,clickable,selected)?.let{return it}
            SystemClock.sleep(150)
        }
        throw AssertionError("Expected visible UI element: $label")
    }

    @Test fun librarySearchAndSettings() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("vesperScreenshots")=="true")
        check(context.packageName.endsWith(".cachecheck"))
        val onboarding=context.getSharedPreferences("vesper_onboarding",0)
        val previous=onboarding.getString("v1",null)
        onboarding.edit().putString("v1","SKIPPED").commit()
        IsolatedLibraryFixture(context).use {
            val activity=instrument.startActivitySync(Intent(context,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
            try {
                Screengrab.setDefaultScreenshotStrategy(UiAutomatorScreenshotStrategy())
                fun navigate(tab:String,labelId:Int,name:String,markerId:Int?=null) {
                    val label=activity.getString(labelId)
                    assertTrue("Navigation action failed: $label",await("vesper_nav_$tab",clickable=true).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await("vesper_nav_$tab",clickable=true,selected=true)
                    markerId?.let{await(activity.getString(it))}
                    SystemClock.sleep(600)
                    assertEquals(context.packageName,automation.rootInActiveWindow?.packageName?.toString())
                    Screengrab.screenshot(name)
                }
                navigate("LIBRARY",R.string.ui_library,"01-library",R.string.ui_add_to_library)
                navigate("SEARCH",R.string.ui_search,"02-search")
                navigate("SETTINGS",R.string.ui_settings,"03-settings",R.string.ui_search_settings)
            } finally {
                instrument.runOnMainSync{activity.finish()}
                onboarding.edit().putString("v1",previous).commit()
            }
        }
    }
}
