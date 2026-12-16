package com.focus.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app drawer's switches from issues 38 and 60. */
class DrawerSettingsTest {

    @Test fun `older settings get swipe down to close and keep the list`() {
        val s = Settings.fromJson(JSONObject("""{"autoLaunch":true}"""))
        assertTrue(s.swipeDownCloses)
        assertTrue(s.showAppsBeforeTyping)
    }

    @Test fun `the drawer switches survive a round trip`() {
        val s = Settings(swipeDownCloses = false, showAppsBeforeTyping = false)
        assertEquals(s, Settings.fromJson(s.toJson()))
        assertFalse(Settings.fromJson(s.toJson()).swipeDownCloses)
        assertFalse(Settings.fromJson(s.toJson()).showAppsBeforeTyping)
    }
}
