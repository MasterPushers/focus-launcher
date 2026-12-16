package com.focus.launcher.ui.home

import com.focus.launcher.data.Settings
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** The next alarm's line under the clock (issue 22). */
class AlarmTextTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val locale = Locale.US

    private fun at(text: String): Long = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun line(alarm: String?, now: String, use24h: Boolean = true): String? =
        alarmText(alarm?.let(::at), at(now), zone, use24h, locale)

    @Test fun `within the next 24 hours the time says it all`() {
        assertEquals("Alarm 07:00", line("2026-12-16T07:00", now = "2026-12-15T23:00"))
        assertEquals("Alarm 07:00", line("2026-12-16T07:00", now = "2026-12-16T06:59"))
        // Tomorrow, but less than a day ahead.
        assertEquals("Alarm 06:30", line("2026-12-16T06:30", now = "2026-12-15T07:00"))
    }

    @Test fun `further away it carries the weekday`() {
        // Tuesday 07:00 seen on Monday 06:00: tomorrow, yet more than 24 hours ahead.
        assertEquals("Alarm Tue 07:00", line("2026-12-15T07:00", now = "2026-12-14T06:00"))
        assertEquals("Alarm Sat 09:15", line("2026-12-19T09:15", now = "2026-12-14T06:00"))
    }

    @Test fun `a week or more ahead it carries the date, as a weekday would be ambiguous`() {
        // Next Tuesday, seen on a Tuesday after the alarm's hour.
        assertEquals("Alarm 22 Dec 08:00", line("2026-12-22T08:00", now = "2026-12-15T10:00"))
        assertEquals("Alarm 1 Jan 10:00", line("2027-01-01T10:00", now = "2026-12-15T10:00"))
    }

    @Test fun `the 12-hour setting is followed`() {
        assertEquals("Alarm 7:00 AM", line("2026-12-16T07:00", now = "2026-12-15T23:00", use24h = false))
        assertEquals("Alarm 7:30 PM", line("2026-12-15T19:30", now = "2026-12-15T10:00", use24h = false))
        assertEquals("Alarm Tue 12:05 AM", line("2026-12-15T00:05", now = "2026-12-13T20:00", use24h = false))
    }

    @Test fun `no alarm, or one already past, is no line`() {
        assertNull(line(null, now = "2026-12-15T10:00"))
        assertNull(line("2026-12-15T09:00", now = "2026-12-15T10:00"))
        assertNull(line("2026-12-15T10:00", now = "2026-12-15T10:00"))
    }

    @Test fun `the line is off by default and its switch survives a round trip`() {
        assertFalse(Settings().showNextAlarm)
        assertFalse(Settings.fromJson(JSONObject("""{"showDate":true}""")).showNextAlarm)
        val on = Settings(showNextAlarm = true)
        assertTrue(Settings.fromJson(on.toJson()).showNextAlarm)
        assertEquals(on, Settings.fromJson(on.toJson()))
    }
}
