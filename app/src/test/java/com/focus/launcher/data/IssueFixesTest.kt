package com.focus.launcher.data

import android.app.usage.UsageEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Issues 60 (split-screen) and 69 (usage access only when something needs it). */
class IssueFixesTest {

    private fun log(vararg e: Pair<Int, String>) = e.asSequence()

    @Test fun `the rule reads Android's own event numbers`() {
        assertEquals(UsageEvents.Event.ACTIVITY_RESUMED, OnScreen.RESUMED)
        assertEquals(UsageEvents.Event.ACTIVITY_PAUSED, OnScreen.PAUSED)
        assertEquals(UsageEvents.Event.SCREEN_NON_INTERACTIVE, OnScreen.SCREEN_OFF)
    }

    @Test fun `an app opened beside another stays on screen`() {
        // Split-screen on Android 14: the second app comes up, the first is never paused.
        val events = log(OnScreen.RESUMED to "music", OnScreen.RESUMED to "clock")
        assertTrue(OnScreen.still(events, "music"))
        assertTrue(OnScreen.still(events, "clock"))
    }

    @Test fun `an app that gave way to another is not on screen`() {
        val events = log(OnScreen.RESUMED to "music", OnScreen.PAUSED to "music", OnScreen.RESUMED to "clock")
        assertFalse(OnScreen.still(events, "music"))
    }

    @Test fun `several activities of one app are counted, and screen off ends them all`() {
        val two = log(OnScreen.RESUMED to "chat", OnScreen.RESUMED to "chat", OnScreen.PAUSED to "chat")
        assertTrue(OnScreen.still(two, "chat"))
        val off = log(OnScreen.RESUMED to "chat", OnScreen.SCREEN_OFF to "android")
        assertFalse(OnScreen.still(off, "chat"))
        // A pause without a resume in the window read does not go below zero.
        assertTrue(OnScreen.still(log(OnScreen.PAUSED to "chat", OnScreen.RESUMED to "chat"), "chat"))
    }

    @Test fun `usage access is needed only while something uses it`() {
        assertTrue(Settings().needsUsageAccess()) // the defaults: screen time, timers and the review are on
        val plain = Settings(showScreenTime = false, timersEnabled = false, weeklyEnabled = false)
        assertFalse(plain.needsUsageAccess())
        assertTrue(plain.copy(timersEnabled = true).needsUsageAccess())
        assertTrue(plain.copy(weeklyEnabled = true).needsUsageAccess())
        assertTrue(plain.copy(showScreenTime = true).needsUsageAccess())
    }
}
