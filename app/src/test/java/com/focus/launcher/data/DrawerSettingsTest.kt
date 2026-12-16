package com.focus.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app drawer's switches from issues 38 and 60. */
class DrawerSettingsTest {

    @Test fun `older settings get swipe down to close`() {
        val s = Settings.fromJson(JSONObject("""{"autoLaunch":true}"""))
        assertTrue(s.swipeDownCloses)
    }

    @Test fun `the drawer switches survive a round trip`() {
        val s = Settings(swipeDownCloses = false)
        assertEquals(s, Settings.fromJson(s.toJson()))
        assertFalse(Settings.fromJson(s.toJson()).swipeDownCloses)
    }
}
