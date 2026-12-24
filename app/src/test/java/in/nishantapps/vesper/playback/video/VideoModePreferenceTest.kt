package `in`.nishantapps.vesper.playback.video

import org.junit.Assert.*
import org.junit.Test

class VideoModePreferenceTest {
    @Test fun preferenceSurvivesNavigationAndTrackChanges() {
        val open=VideoModePreference().select("song1").markAttempt("song1")
        assertTrue(open.enabled)
        assertFalse(open.shouldOpen("song1",true,true,true,true))
        assertTrue(open.observe("song2").shouldOpen("song2",true,true,true,true))
        assertTrue(open.nextPlayback().observe("song1").shouldOpen("song1",true,true,true,true))
    }

    @Test fun backgroundSuspendsAndRestoresEvenWhenPaused() {
        val mode=VideoModePreference().select("song1").markAttempt("song1").suspendForBackground("song1")
        assertTrue(mode.enabled)
        assertFalse(mode.shouldOpen("song1",true,false,true,true))
        assertTrue(mode.shouldOpen("song1",true,true,true,false))
        assertFalse(mode.markAttempt("song1").shouldOpen("song1",true,true,true,false))
    }

    @Test fun failedMatchDoesNotRetryUntilNewSongOrExplicitSelection() {
        val failed=VideoModePreference().select("song1").markAttempt("song1")
        assertFalse(failed.observe("song1").shouldOpen("song1",true,true,true,true))
        assertTrue(failed.observe("song2").shouldOpen("song2",true,true,true,true))
        assertTrue(failed.select("song1").shouldOpen("song1",true,true,true,true))
    }

    @Test fun localRecordingIsNotAutomaticallySearchedButExplicitLocalVideoCanRestore() {
        val mode=VideoModePreference().select("remote").markAttempt("remote").observe("local")
        assertFalse(mode.shouldOpen("local",false,true,true,true))
        val explicit=mode.select("local").markAttempt("local").suspendForBackground("local")
        assertTrue(explicit.shouldOpen("local",false,true,true,false))
    }

    @Test fun selectingAudioOrDismissingPreventsAutomaticRestoration() {
        val off=VideoModePreference().select("song1").markAttempt("song1").suspendForBackground("song1").disable()
        assertFalse(off.enabled)
        assertFalse(off.observe("song2").shouldOpen("song2",true,true,true,true))
    }
}
