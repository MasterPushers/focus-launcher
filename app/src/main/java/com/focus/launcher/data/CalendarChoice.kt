package com.focus.launcher.data

import org.json.JSONArray
import org.json.JSONObject

/*
 * Which calendars the home screen shows (issue 47). One calendar stays the normal case and the
 * default ([CALENDAR_AUTO]); several can be shown together, e.g. your own, birthdays and holidays.
 *
 * Stored so that every build understands it: "calendarKey" is the first calendar, which is all an
 * older build reads (it then shows that one calendar), and "calendarKeys" lists all of them, only
 * when there are several. Personal and work calendars are told apart by their key ("p:" / "w:",
 * [CalendarInfo.key]): their ids are separate numbers.
 */

/** One real calendar or several; [CALENDAR_AUTO] or [CALENDAR_ALL] only alone. Never empty. */
fun normalizedCalendarKeys(keys: List<String>): List<String> {
    val clean = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val first = clean.firstOrNull() ?: return listOf(CALENDAR_AUTO)
    if (first == CALENDAR_AUTO || first == CALENDAR_ALL) return listOf(first)
    return clean.filter { it != CALENDAR_AUTO && it != CALENDAR_ALL }
}

/** [Settings.calendarKeys] set the only way that keeps them valid. */
fun Settings.withCalendars(keys: List<String>): Settings = copy(calendarKeys = normalizedCalendarKeys(keys))

/** "All calendars together" is chosen. */
val Settings.allCalendars: Boolean get() = calendarKeys.firstOrNull() == CALENDAR_ALL

/**
 * What the picker's "Done" saves: the ticked calendars in the order of the list (main calendars
 * first), so that the first one, the one an older build shows, is the main one. None ticked: back
 * to the automatic choice, as on a new phone.
 */
fun chosenCalendarKeys(listOrder: List<String>, ticked: Set<String>): List<String> =
    normalizedCalendarKeys(listOrder.filter { it in ticked })

internal fun JSONObject.putCalendarKeys(keys: List<String>) {
    put("calendarKey", keys.firstOrNull() ?: CALENDAR_AUTO)
    if (keys.size > 1) put("calendarKeys", JSONArray(keys))
}

internal fun calendarKeysFromJson(o: JSONObject): List<String> {
    val first = o.optString("calendarKey").ifEmpty {
        // Written for a few hours by an earlier build as a bare personal-calendar id.
        when (val legacy = o.optLong("calendarId", -1L)) {
            -1L -> CALENDAR_AUTO
            -2L -> CALENDAR_ALL
            else -> "p:$legacy"
        }
    }
    val several = o.optJSONArray("calendarKeys")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    // The list counts only while it agrees with "calendarKey": a key set on its own (by hand, or
    // by a tool that knows only that one) wins over a list left over from before.
    return normalizedCalendarKeys(if (several.size > 1 && several.first() == first) several else listOf(first))
}

/** For the home screen and settings: the one calendar's short name, or "3 calendars". Null for all of them. */
fun calendarsLabel(calendars: List<CalendarInfo>?): String? = when {
    calendars.isNullOrEmpty() -> null
    calendars.size == 1 -> calendars[0].shortName
    else -> "${calendars.size} calendars"
}
