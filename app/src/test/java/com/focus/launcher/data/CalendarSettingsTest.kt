package com.focus.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The calendar's settings: which app a tap opens (issues 17, 34). */
class CalendarSettingsTest {

    @Test fun `no calendar app chosen opens the phone's own, as before`() {
        assertEquals("", Settings().calendarApp)
        assertEquals("", Settings.fromJson(JSONObject("""{"calendarKey":"p:3"}""")).calendarApp)
    }

    @Test fun `a chosen calendar app survives a round trip`() {
        val s = Settings(calendarApp = "org.fossify.calendar/org.fossify.calendar.activities.SplashActivity")
        assertEquals(s, Settings.fromJson(s.toJson()))
    }
}
