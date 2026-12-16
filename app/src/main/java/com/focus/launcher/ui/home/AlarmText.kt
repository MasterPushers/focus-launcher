package com.focus.launcher.ui.home

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val DAY_MS = 24 * 3_600_000L

/**
 * The next alarm as one short line under the clock (issue 22), in the clock's own 12/24-hour
 * format:
 *  - "Alarm 07:00" when it rings within the next 24 hours: a time alone cannot be read as any other
 *    day then (Android's lock screen draws its alarm the same way);
 *  - "Alarm Tue 07:00" when it is further away but within the coming six days;
 *  - "Alarm 24 Dec 07:00" beyond that, where a weekday alone would be ambiguous.
 * Null when there is no alarm, or its time has passed (a reading the system has not replaced yet).
 * The alarm's own name is never shown: Android hands other apps only its time.
 */
fun alarmText(triggerAt: Long?, now: Long, zone: ZoneId, use24h: Boolean, locale: Locale): String? {
    if (triggerAt == null || triggerAt <= now) return null
    val at = Instant.ofEpochMilli(triggerAt).atZone(zone)
    val time = if (use24h) at.format(DateTimeFormatter.ofPattern("HH:mm", locale))
    else at.format(DateTimeFormatter.ofPattern("h:mm", locale)) + " " + at.format(DateTimeFormatter.ofPattern("a", locale)).uppercase(locale)
    val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), at.toLocalDate())
    val day = when {
        triggerAt - now < DAY_MS -> null
        days in 1..6 -> at.format(DateTimeFormatter.ofPattern("EEE", locale))
        else -> at.format(DateTimeFormatter.ofPattern("d MMM", locale))
    }
    return if (day == null) "Alarm $time" else "Alarm $day $time"
}
