package com.focus.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The settings behind issue 31's wishes: system theme, screen time on or off, apps not counted. */
class WishlistSettingsTest {

    @Test fun `older settings keep their theme and screen time, and count every app`() {
        val old = JSONObject("""{"dark":false}""")
        val s = Settings.fromJson(old)
        assertFalse(s.dark)
        assertFalse(s.themeFollowsSystem)
        assertTrue(s.showScreenTime)
        assertTrue(s.notCounted.isEmpty())
    }

    @Test fun `the new settings survive a round trip`() {
        val s = Settings(themeFollowsSystem = true, dark = false, showScreenTime = false, notCounted = setOf("com.example.maps", "com.example.clock"))
        assertEquals(s, Settings.fromJson(s.toJson()))
    }

    @Test fun `following the system decides the theme, the fixed choice otherwise`() {
        assertTrue(Settings(themeFollowsSystem = true, dark = false).darkFor(systemDark = true))
        assertFalse(Settings(themeFollowsSystem = true, dark = true).darkFor(systemDark = false))
        assertTrue(Settings(dark = true).darkFor(systemDark = false))
        assertFalse(Settings(dark = false).darkFor(systemDark = true))
    }

    @Test fun `the split clock shows what is switched on`() {
        assertEquals(SplitSide.CALENDAR, Settings(showCalendar = true, splitSide = SplitSide.CALENDAR).splitShows())
        assertEquals(SplitSide.SCREEN_TIME, Settings(showCalendar = true, splitSide = SplitSide.SCREEN_TIME).splitShows())
        // The calendar is chosen but switched off: screen time, as before.
        assertEquals(SplitSide.SCREEN_TIME, Settings(showCalendar = false, splitSide = SplitSide.CALENDAR).splitShows())
        // Screen time is switched off: the calendar takes its place, or nothing does.
        assertEquals(SplitSide.CALENDAR, Settings(showCalendar = true, splitSide = SplitSide.SCREEN_TIME, showScreenTime = false).splitShows())
        assertNull(Settings(showCalendar = false, showScreenTime = false).splitShows())
    }

    @Test fun `choosing a side switches its section on`() {
        val off = Settings(showCalendar = false, showScreenTime = false)
        assertEquals(SplitSide.SCREEN_TIME, off.withSplitSide(SplitSide.SCREEN_TIME).splitShows())
        assertEquals(SplitSide.CALENDAR, off.withSplitSide(SplitSide.CALENDAR).splitShows())
    }

    @Test fun `apps not counted leave the totals and nothing else`() {
        val hours = { minutes: Long -> LongArray(24).also { it[9] = minutes * 60_000 } }
        val day = DayUsage(LocalDate.of(2026, 12, 4), mapOf("maps" to hours(40), "reader" to hours(15)), unlocks = 7)
        val counted = day.without(setOf("maps"))
        assertEquals(15 * 60_000L, counted.total)
        assertEquals(setOf("reader"), counted.perApp.keys)
        assertEquals(7, counted.unlocks)
        assertEquals(55 * 60_000L, day.total) // the day itself is untouched: timers still read it
    }

    @Test fun `nothing to leave out returns the same day`() {
        val day = DayUsage(LocalDate.of(2026, 12, 4), mapOf("reader" to LongArray(24)), unlocks = 1)
        assertSame(day, day.without(emptySet()))
        assertSame(day, day.without(setOf("not-used-today")))
    }
}
