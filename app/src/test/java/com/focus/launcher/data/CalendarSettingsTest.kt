package com.focus.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The calendar's settings: which app a tap opens (issues 17, 34) and which calendars are shown (issue 47). */
class CalendarSettingsTest {

    @Test fun `no calendar app chosen opens the phone's own, as before`() {
        assertEquals("", Settings().calendarApp)
        assertEquals("", Settings.fromJson(JSONObject("""{"calendarKey":"p:3"}""")).calendarApp)
    }

    @Test fun `a chosen calendar app survives a round trip`() {
        val s = Settings(calendarApp = "org.fossify.calendar/org.fossify.calendar.activities.SplashActivity")
        assertEquals(s, Settings.fromJson(s.toJson()))
    }

    // ---- Several calendars (issue 47) ----

    @Test fun `one calendar chosen automatically stays the default`() {
        assertEquals(listOf(CALENDAR_AUTO), Settings().calendarKeys)
        assertEquals(listOf(CALENDAR_AUTO), Settings.fromJson(JSONObject()).calendarKeys)
    }

    @Test fun `settings from before keep their one calendar`() {
        assertEquals(listOf("p:3"), Settings.fromJson(JSONObject("""{"calendarKey":"p:3"}""")).calendarKeys)
        assertEquals(listOf("w:2"), Settings.fromJson(JSONObject("""{"calendarKey":"w:2"}""")).calendarKeys)
        assertEquals(listOf(CALENDAR_ALL), Settings.fromJson(JSONObject("""{"calendarKey":"all"}""")).calendarKeys)
        assertEquals(listOf(CALENDAR_AUTO), Settings.fromJson(JSONObject("""{"calendarKey":"auto"}""")).calendarKeys)
    }

    @Test fun `the bare calendar id of an early build still reads`() {
        assertEquals(listOf("p:7"), Settings.fromJson(JSONObject("""{"calendarId":7}""")).calendarKeys)
        assertEquals(listOf(CALENDAR_ALL), Settings.fromJson(JSONObject("""{"calendarId":-2}""")).calendarKeys)
    }

    @Test fun `one calendar is stored exactly as before`() {
        val json = Settings(calendarKeys = listOf("p:3")).toJson()
        assertEquals("p:3", json.getString("calendarKey"))
        assertFalse(json.has("calendarKeys"))
    }

    @Test fun `several calendars survive a round trip`() {
        val s = Settings().withCalendars(listOf("p:3", "p:8", "w:3"))
        assertEquals(listOf("p:3", "p:8", "w:3"), s.calendarKeys)
        assertEquals(s, Settings.fromJson(s.toJson()))
    }

    @Test fun `an older build reading several finds the first one where it looks`() {
        val json = Settings().withCalendars(listOf("p:3", "p:8")).toJson()
        // An older build reads "calendarKey" only, and shows that one calendar.
        assertEquals("p:3", json.getString("calendarKey"))
        assertEquals(2, json.getJSONArray("calendarKeys").length())
    }

    @Test fun `a calendar key set on its own wins over a list left from before`() {
        // e.g. an older build, or a hand-edited file, changed only "calendarKey".
        val json = JSONObject("""{"calendarKey":"p:9","calendarKeys":["p:3","p:4"]}""")
        assertEquals(listOf("p:9"), Settings.fromJson(json).calendarKeys)
    }

    @Test fun `automatic and all stand alone, and nothing is listed twice`() {
        assertEquals(listOf(CALENDAR_AUTO), normalizedCalendarKeys(emptyList()))
        assertEquals(listOf(CALENDAR_AUTO), normalizedCalendarKeys(listOf("", " ")))
        assertEquals(listOf(CALENDAR_ALL), normalizedCalendarKeys(listOf(CALENDAR_ALL, "p:1")))
        assertEquals(listOf("p:1", "p:2"), normalizedCalendarKeys(listOf("p:1", CALENDAR_AUTO, "p:2", "p:1", CALENDAR_ALL)))
    }

    @Test fun `a personal and a work calendar with the same id are two calendars`() {
        assertEquals(listOf("p:5", "w:5"), normalizedCalendarKeys(listOf("p:5", "w:5")))
    }

    @Test fun `done saves the ticked calendars in the list's order`() {
        val list = listOf("p:1", "p:2", "p:3", "w:1")
        assertEquals(listOf("p:1", "w:1"), chosenCalendarKeys(list, setOf("w:1", "p:1")))
        assertEquals(listOf("p:2"), chosenCalendarKeys(list, setOf("p:2")))
        // Ticked, then gone from the phone: left out.
        assertEquals(listOf("p:3"), chosenCalendarKeys(list, setOf("p:3", "p:99")))
        // Nothing ticked: back to the automatic choice.
        assertEquals(listOf(CALENDAR_AUTO), chosenCalendarKeys(list, emptySet()))
    }

    @Test fun `all calendars is recognised`() {
        assertTrue(Settings().withCalendars(listOf(CALENDAR_ALL)).allCalendars)
        assertFalse(Settings().allCalendars)
        assertFalse(Settings().withCalendars(listOf("p:1", "p:2")).allCalendars)
    }

    @Test fun `the home screen names one calendar, or counts several`() {
        val mine = CalendarInfo(1, "name@example.com", "name@example.com", isPrimary = true)
        val birthdays = CalendarInfo(2, "Birthdays", "name@example.com", isPrimary = false)
        val holidays = CalendarInfo(3, "Holidays", "name@example.com", isPrimary = false)
        assertNull(calendarsLabel(null))
        assertNull(calendarsLabel(emptyList()))
        assertEquals("name", calendarsLabel(listOf(mine)))
        assertEquals("3 calendars", calendarsLabel(listOf(mine, birthdays, holidays)))
    }
}
