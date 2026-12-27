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

    private fun scroll(root:AccessibilityNodeInfo?,direction:Int):Boolean {
        if(root==null)return false
        if(root.isVisibleToUser && root.isScrollable &&
            root.performAction(direction))return true
        for(i in 0 until root.childCount)if(scroll(root.getChild(i),direction))return true
        return false
    }

    private fun reveal(label:String,clickable:Boolean=false):AccessibilityNodeInfo {
        for(direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            repeat(16) {
                find(automation.rootInActiveWindow,label,clickable)?.let{return it}
                if(!scroll(automation.rootInActiveWindow,direction))return@repeat
                SystemClock.sleep(500)
            }
        }
        return await(label,clickable)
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
                fun open(tag:String) {
                    assertTrue("Could not open $tag",reveal(tag,true).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    SystemClock.sleep(650)
                }
                fun shot(name:String,marker:String) {
                    reveal(marker)
                    SystemClock.sleep(600)
                    assertEquals(context.packageName,automation.rootInActiveWindow?.packageName?.toString())
                    Screengrab.screenshot(name)
                }
                fun back() {
                    instrument.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
                    SystemClock.sleep(650)
                }
                open("vesper_settings_ACCOUNT")
                open("vesper_settings_integrations")
                shot("04-integrations","vesper_settings_discord")
                // The OAuth-gated detail page requires a real account. CI must never open
                // a provider login or manufacture an authenticated session.
                assertNull(find(automation.rootInActiveWindow,activity.getString(R.string.ui_discord_oauth_not_rpc)))
                back()
                back()
                open("vesper_settings_PLAYBACK")
                shot("06-playback","vesper_settings_equalizer")
                open("vesper_settings_equalizer")
                shot("07-equalizer",activity.getString(R.string.ui_eq_room))
                back()
                shot("08-sleep-timer",activity.getString(R.string.ui_sleep_timer_duration))
                // Exercise the real switch without playing media or waiting for expiration.
                val timerLabel=activity.getString(R.string.ui_sleep_timer)
                val timer=reveal(timerLabel,true)
                assertTrue("Sleep timer must expose switch semantics",timer.isCheckable)
                assertFalse("Sleep timer starts disabled",timer.isChecked)
                try {
                    assertTrue(timer.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    SystemClock.sleep(750)
                    assertTrue("Sleep timer did not start",reveal(timerLabel,true).isChecked)
                } finally {
                    val current=await(timerLabel,true)
                    if(current.isChecked)assertTrue(current.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                }
                SystemClock.sleep(750)
                assertFalse("Sleep timer did not cancel",await(timerLabel,true).isChecked)
                // Android Back works even when the header is scrolled out of view.
                back()
                open("vesper_settings_CUSTOMIZATION")
                shot("09-haptics",activity.getString(R.string.ui_slider_haptics_scope))
                back()
                open("vesper_settings_APPEARANCE")
                open("vesper_settings_page_APP_LANGUAGE")
                shot("10-app-language",activity.getString(R.string.ui_available_languages))
                back()
                await("vesper_settings_page_APP_LANGUAGE",true)

            } finally {
                instrument.runOnMainSync{activity.finish()}
                onboarding.edit().putString("v1",previous).commit()
            }
        }
    }
}
