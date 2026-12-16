package com.focus.launcher.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** [Settings.calendarKeys] values that are not a real calendar, each only ever alone; real ones are [CalendarInfo.key]. */
const val CALENDAR_AUTO = "auto"
const val CALENDAR_ALL = "all"

data class CalEvent(
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
) {
    /** All-day events are stored as UTC midnights; read them in UTC or they drift a day. */
    fun date(zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(begin).atZone(if (allDay) ZoneOffset.UTC else zone).toLocalDate()
}

/** One calendar on the phone, e.g. "Family" under name@gmail.com, or one inside the Work profile. */
data class CalendarInfo(
    val id: Long,
    val name: String,
    val account: String,
    val isPrimary: Boolean,
    /** Lives in the Android Work profile and is read through the cross-profile calendar API. */
    val work: Boolean = false,
) {
    /** Stable id for settings. Personal and work calendars have separate id spaces. */
    val key: String get() = (if (work) "w:" else "p:") + id

    /** For the picker: "Family  ·  name@gmail.com", or just the name when it already is the account. */
    val label: String get() = if (account.isEmpty() || account == name) name else "$name  ·  $account"

    /** For the home screen: a calendar named after its e-mail address is shown without the domain. */
    val shortName: String get() = if ('@' in name) name.substringBefore('@') else name
}

/** What the home screen's calendar section shows: one calendar or a few (null = all) and their next events. */
class Agenda(val keys: List<String>, val calendars: List<CalendarInfo>?, val events: List<CalEvent>, val loadedAt: Long)

object CalendarRepository {
    @Volatile
    private var cachedAgenda: Agenda? = null

    /** Forget the cached agenda; the calendar provider reported a change. */
    fun invalidate() {
        cachedAgenda = null
    }

    /**
     * The agenda for the calendar setting [keys]. Working it out takes three provider queries
     * (list calendars, count events to find the lived-in one, read the next events), and a launcher
     * comes back to its home screen a hundred times a day, so the answer is kept until the
     * calendar actually changes ([invalidate]), an event in it ends, or it is ten minutes old.
     * The cache is keyed by the whole list, "p:" and "w:" included: a personal and a work calendar
     * can have the same id.
     */
    suspend fun agenda(context: Context, keys: List<String>): Agenda {
        val now = System.currentTimeMillis()
        cachedAgenda?.let { cached ->
            val fresh = cached.keys == keys && now - cached.loadedAt < AGENDA_MAX_AGE_MS && cached.events.none { !it.allDay && it.end < now }
            if (fresh) return cached
        }
        val chosen = choose(context, keys, calendars(context))
        return Agenda(keys, chosen, upcoming(context, chosen), now).also { cachedAgenda = it }
    }

    private const val AGENDA_MAX_AGE_MS = 10 * 60_000L

    fun hasAccess(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Every calendar synced to the phone, primary ones first. */
    suspend fun calendars(context: Context): List<CalendarInfo> = withContext(Dispatchers.IO) {
        if (!hasAccess(context)) return@withContext emptyList()
        val out = ArrayList<CalendarInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.ACCOUNT_NAME,
                    CalendarContract.Calendars.IS_PRIMARY,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val account = c.getString(2).orEmpty()
                    out += CalendarInfo(
                        id = c.getLong(0),
                        name = c.getString(1)?.trim().orEmpty().ifEmpty { account.ifEmpty { "Calendar" } },
                        account = account,
                        isPrimary = c.getInt(3) != 0,
                    )
                }
            }
        } catch (_: Exception) {
        }
        out.sortedWith(compareByDescending<CalendarInfo> { it.isPrimary }.thenBy { it.name.lowercase() }) + workCalendars(context)
    }

    /**
     * True when the phone has an Android Work profile (whose calendars live behind a separate door).
     * Android 15's private space is no work profile (issue 15): UserManager lists it among the
     * profiles even to apps that may not see it, LauncherApps leaves it out, and to the default home
     * app that may see it, LauncherApps says what it is.
     */
    fun hasWorkProfile(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            (context.getSystemService(UserManager::class.java)?.userProfiles?.size ?: 1) > 1
        } else {
            val launcherApps = context.getSystemService(LauncherApps::class.java)
            anyWorkProfile(launcherApps.profiles.map { launcherApps.kindOf(it) })
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Calendars inside the Work profile, through Android's cross-profile calendar API. This only
     * returns anything when the organisation that manages the profile has allowed this app; when
     * it has not, the list is simply empty. The API never exposes calendar names.
     */
    private fun workCalendars(context: Context): List<CalendarInfo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val out = ArrayList<CalendarInfo>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.ENTERPRISE_CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val primary = c.getInt(1) != 0
                    out += CalendarInfo(c.getLong(0), if (primary) "Work calendar" else "Work calendar ${out.size + 1}", "Work profile", primary, work = true)
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /**
     * Which calendars the home screen shows: the ones picked in settings (usually one), or, until
     * the user picks, the main calendar that actually has something coming up. (The first primary
     * calendar is often an empty "local account" or an old address.) Picked calendars that are gone
     * are left out; with none left it is the automatic choice again. Null means "all calendars
     * together" (also when there is no calendar to choose at all).
     */
    suspend fun choose(context: Context, keys: List<String>, available: List<CalendarInfo>): List<CalendarInfo>? = when (keys.firstOrNull()) {
        CALENDAR_ALL -> null
        CALENDAR_AUTO, null -> busiest(context, available)?.let { listOf(it) }
        else -> available.filter { it.key in keys }.ifEmpty { null } ?: busiest(context, available)?.let { listOf(it) }
    }

    private suspend fun busiest(context: Context, available: List<CalendarInfo>): CalendarInfo? {
        val personal = available.filter { !it.work }
        if (personal.isEmpty()) return available.firstOrNull()
        val counts = upcomingCounts(context, available)
        val mains = personal.filter { it.isPrimary }
        return mains.filter { (counts[it.key] ?: 0) > 0 }.maxByOrNull { counts[it.key] ?: 0 }
            ?: personal.filter { (counts[it.key] ?: 0) > 0 }.maxByOrNull { counts[it.key] ?: 0 }
            ?: mains.firstOrNull()
            ?: personal.first()
    }

    /** [CalendarInfo.key] -> number of events in the next two weeks. Tells a lived-in calendar from an empty one. */
    suspend fun upcomingCounts(context: Context, available: List<CalendarInfo>): Map<String, Int> = withContext(Dispatchers.IO) {
        val out = HashMap<String, Int>()
        if (!hasAccess(context)) return@withContext out
        val now = System.currentTimeMillis()
        fun count(base: android.net.Uri, prefix: String) {
            try {
                val uri = base.buildUpon().also {
                    ContentUris.appendId(it, now)
                    ContentUris.appendId(it, now + 14 * 86_400_000L)
                }.build()
                context.contentResolver.query(uri, arrayOf(CalendarContract.Instances.CALENDAR_ID), null, null, null)
                    ?.use { c -> while (c.moveToNext()) out.merge(prefix + c.getLong(0), 1, Int::plus) }
            } catch (_: Exception) {
            }
        }
        count(CalendarContract.Instances.CONTENT_URI, "p:")
        if (available.any { it.work } && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            count(CalendarContract.Instances.ENTERPRISE_CONTENT_URI, "w:")
        }
        out
    }

    /**
     * The next few events, soonest first, from [calendars] (null = every visible personal calendar).
     * Personal and work calendars live behind different doors with separate ids, so each door is
     * asked for its own calendars (`CALENDAR_ID IN (…)`) and the answers are merged.
     */
    suspend fun upcoming(context: Context, calendars: List<CalendarInfo>?, max: Int = 3, daysAhead: Int = 7): List<CalEvent> =
        withContext(Dispatchers.IO) {
            if (!hasAccess(context)) return@withContext emptyList()
            // "Visible" is a switch inside the calendar app. It filters the everything-together
            // view, but a calendar the user picked here by name is shown regardless.
            if (calendars == null) return@withContext read(context, CalendarContract.Instances.CONTENT_URI, null, max, daysAhead)
            val personal = calendars.filter { !it.work }.map { it.id }
            val work = calendars.filter { it.work }.map { it.id }
            val mine = if (personal.isEmpty()) emptyList() else read(context, CalendarContract.Instances.CONTENT_URI, personal, max, daysAhead)
            val theirs = if (work.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) emptyList()
            else read(context, CalendarContract.Instances.ENTERPRISE_CONTENT_URI, work, max, daysAhead)
            if (theirs.isEmpty()) mine else (mine + theirs).sortedBy { it.begin }.take(max)
        }

    /** Up to [max] events from [base] in the next [daysAhead] days: from the calendars [ids], or from every visible one (null). */
    private fun read(context: Context, base: android.net.Uri, ids: List<Long>?, max: Int, daysAhead: Int): List<CalEvent> {
        val now = System.currentTimeMillis()
        val uri = base.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, now + daysAhead * 86_400_000L)
        }.build()
        // The cross-profile door only admits a short list of columns, so keep its query minimal.
        val selection = if (ids == null) "${CalendarContract.Instances.VISIBLE} = 1"
        else "${CalendarContract.Instances.CALENDAR_ID} IN (${ids.joinToString(",") { "?" }})"
        val out = ArrayList<CalEvent>()
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                ),
                selection,
                ids?.map { it.toString() }?.toTypedArray(),
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                val today = LocalDate.now()
                while (c.moveToNext() && out.size < max) {
                    val event = CalEvent(
                        title = stripEmoji(c.getString(0).orEmpty()).ifEmpty { "(No title)" },
                        begin = c.getLong(1),
                        end = c.getLong(2),
                        allDay = c.getInt(3) != 0,
                    )
                    // Skip all-day entries that really belong to yesterday (UTC storage quirk).
                    if (event.allDay && event.date().isBefore(today)) continue
                    if (!event.allDay && event.end < now) continue
                    out += event
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /**
     * Removes emoji and the invisible characters that glue them together. The launcher is text in
     * black and white; a green heart in an event title has no place in it.
     */
    fun stripEmoji(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            val emoji = cp in 0x1F000..0x1FAFF ||   // pictographs, emoticons, transport, flags, skin tones
                cp in 0x2600..0x27BF ||             // misc symbols and dingbats
                cp in 0x2300..0x23FF ||             // watch, hourglass, media controls
                cp in 0x2B00..0x2BFF ||             // stars, large squares, arrows
                cp in 0xE0020..0xE007F ||           // tag characters used in some flags
                cp == 0xFE0F || cp == 0x200D || cp == 0x20E3 // variation selector, joiner, keycap
            if (!emoji) out.appendCodePoint(cp)
        }
        return out.toString().replace(Regex("\\s{2,}"), " ").trim()
    }
}
