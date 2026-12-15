package `in`.nishantapps.vesper.ui.player.share

import org.junit.Assert.*
import org.junit.Test

class ShareRoutesTest {
    @Test fun groupsByPackageAndPreservesDifferentPayloads() {
        val link=ShareRoute("com.example.social","Share","Social","Social",ShareKind.LINK)
        val groups=groupShareRoutes(listOf(link,link,link.copy(kind=ShareKind.VIDEO),
            link.copy(activityName="Story",activityLabel="Stories",kind=ShareKind.INSTAGRAM_STORY),
            link.copy(packageName="com.example.other")))
        assertEquals(2,groups.size)
        val social=groups.single{it.packageName=="com.example.social"}
        assertEquals(3,social.options.size)
        assertEquals(setOf(ShareKind.LINK,ShareKind.VIDEO,ShareKind.INSTAGRAM_STORY),social.options.map{it.kind}.toSet())
    }
    @Test fun preservesAdvertisedSpecificDestinationsAndDoesNotInventOptions() {
        val status=ShareRoute("com.whatsapp","StatusActivity","WhatsApp","My status",ShareKind.VIDEO)
        val app=groupShareRoutes(listOf(status)).single()
        assertEquals("My status",app.options.single().label)
        assertEquals("StatusActivity",app.options.single().activityName)
        assertFalse(app.options.single().generic)
    }
    @Test fun ambiguousLabelsUsePackageScopedChooser() {
        val route=ShareRoute("com.example","A","Example","Example",ShareKind.VIDEO)
        val option=groupShareRoutes(listOf(route,route.copy(activityName="B"))).single().options.single()
        assertNull(option.activityName)
        assertEquals("com.example",option.packageName)
        assertTrue(option.generic)
    }
}
