package com.focus.launcher.data

import org.json.JSONArray
import org.json.JSONObject

enum class FontChoice(val label: String) { SANS("Sans"), SERIF("Serif"), MONO("Mono") }

/**
 * SPLIT: the clock on the left, one section on the right, a single vertical line between them and
 * no frame around it. RING: the clock inside a circle whose arc is the battery (or the day).
 */
enum class ClockStyle(val label: String) { SPLIT("Split"), RING("Ring"), PLAIN("Plain") }

/** What the right half of the split clock shows. The section shown there is not repeated below. */
enum class SplitSide(val label: String) { CALENDAR("Calendar"), SCREEN_TIME("Screen time") }

/** What the arc of the clock ring stands for. */
enum class RingMode(val label: String) { BATTERY("Battery level"), DAY("Day passed") }

/** How an app appears when it is opened from the launcher. */
enum class LaunchAnimation(val label: String) { FAST("Fast"), SYSTEM("System default") }

enum class HomeAlign(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

/** Order of the app list in the drawer. */
enum class DrawerSort(val label: String) { ALPHA("A–Z"), MOST_USED("Most used"), RECENT("Recent") }

enum class TimeFormat(val label: String) { SYSTEM("Follow system"), H24("24-hour"), H12("12-hour") }

const val MAX_FAVORITES = 5

/** Corner shortcuts that resolve to whatever the phone's default dialer / camera is. */
const val SHORTCUT_PHONE = "auto:phone"
const val SHORTCUT_CAMERA = "auto:camera"

/** What a tap on the clock does. Anything that is not one of these is an [AppEntry.key] to open. */
const val TAP_ALARMS = "tap:alarms"
const val TAP_CALENDAR = "tap:calendar"
const val TAP_SCREEN_TIME = "tap:screentime"
const val TAP_BATTERY = "tap:battery"
const val TAP_NOTHING = "tap:none"

/**
 * Every user-facing preference of the launcher. Immutable; changed through [SettingsStore.update].
 *
 * App references ([favorites], [hidden], [renames], shortcuts) use [AppEntry.key].
 * Timers ([appLimits]) are keyed by package name because usage is tracked per package.
 */
data class Settings(
    // Appearance
    /** The fixed theme: black (true) or white. Also what [themeFollowsSystem] falls back to on its own. */
    val dark: Boolean = true,
    /** Black while the phone is in dark mode, white while it is not (issue 31). Off: [dark] decides. */
    val themeFollowsSystem: Boolean = false,
    val font: FontChoice = FontChoice.SANS,
    val textScale: Float = 1f,
    val hideStatusBar: Boolean = false,
    val launchAnimation: LaunchAnimation = LaunchAnimation.FAST,

    // Home
    val clockStyle: ClockStyle = ClockStyle.SPLIT,
    /** Right half of the split clock. CALENDAR needs [showCalendar]; without it screen time is shown. */
    val splitSide: SplitSide = SplitSide.CALENDAR,
    val ringMode: RingMode = RingMode.BATTERY,
    val clockTap: String = TAP_ALARMS,
    /**
     * Today's screen time under the clock (or in the right half of the split clock). Off: no screen
     * time on the home screen at all; the review keeps it (issue 31).
     */
    val showScreenTime: Boolean = true,
    val timeFormat: TimeFormat = TimeFormat.SYSTEM,
    val showDate: Boolean = true,
    /** The next alarm as one small line under the clock (issue 22). */
    val showNextAlarm: Boolean = false,
    val showCalendar: Boolean = false,
    /**
     * The calendars shown on the home screen: one [CalendarInfo.key] (the normal case), several
     * shown together (issue 47), or [CALENDAR_AUTO] / [CALENDAR_ALL] alone. Set it with
     * [withCalendars]; how it is stored, readable by older builds too: `CalendarChoice.kt`.
     */
    val calendarKeys: List<String> = listOf(CALENDAR_AUTO),
    /** [AppEntry.key] of the app a tap on the calendar opens (issues 17, 34). "" = the phone's own calendar app, as before. */
    val calendarApp: String = "",
    /** The Mon-Sun strip with today marked. Off: the ring already carries the date. */
    val showWeekStrip: Boolean = false,
    /** Previous, play or pause, next, and what is playing, as a section of the home screen. */
    val showMusic: Boolean = false,
    /**
     * The music section leaves the home screen while nothing is playing and comes back with the
     * music (the owner's wish). Off = it is always there, as a way into the music app.
     */
    val musicAutoHide: Boolean = true,
    /** A few lines of the user's own as a section of the home screen; [note] is the text. */
    val showNote: Boolean = false,
    val note: String = "",
    /** [AppEntry.key] opened by a tap on the music section while nothing is playing. "" = not chosen yet: the first tap asks. */
    val musicApp: String = "",
    /** [AppEntry.key] of the notes app offered next to the note's title; "" = none. */
    val noteApp: String = "",
    /** With a notes app chosen: a link to one page in it (what its "copy link" gives). Blank = the app's own start screen. */
    val noteLink: String = "",
    val homeAlign: HomeAlign = HomeAlign.CENTER,
    val favorites: List<String> = emptyList(),
    val showShortcuts: Boolean = true,
    val leftShortcut: String = SHORTCUT_PHONE,
    val rightShortcut: String = SHORTCUT_CAMERA,

    // Drawer
    val autoKeyboard: Boolean = false,
    val autoLaunch: Boolean = false,
    val showRecentInstalls: Boolean = true,
    val showUsageInDrawer: Boolean = true,
    /** A swipe down that starts with the app list at its top goes back home, as Back does (issue 38). */
    val swipeDownCloses: Boolean = true,
    /** The app list shows before anything is typed. Off: the drawer is a bare search bar until then (issue 60). */
    val showAppsBeforeTyping: Boolean = true,
    val drawerSort: DrawerSort = DrawerSort.ALPHA,
    val hidden: Set<String> = emptySet(),
    val renames: Map<String, String> = emptyMap(),
    /** Named groups of apps (issue 64). One pinned to home is a "folder:<id>" entry of [favorites]. */
    val folders: List<AppFolder> = emptyList(),

    // App timers
    val timersEnabled: Boolean = true,
    /** Daily minutes applied to every social app without its own limit. 0 = off. */
    val socialDefaultMin: Int = 30,
    /** Daily minutes applied to every game without its own limit. 0 = off. */
    val gameDefaultMin: Int = 30,
    /** Daily minutes applied to every video / streaming app without its own limit. 0 = off. */
    val videoDefaultMin: Int = 0,
    /** package -> daily minutes. 0 means "explicitly unlimited", overriding the category default. */
    val appLimits: Map<String, Int> = emptyMap(),
    val allowContinue: Boolean = true,
    val continueOptions: List<Int> = listOf(1, 5, 15),
    val allowBypass: Boolean = true,
    /** After "ignore the limit for today", still ask before every single open of that app. */
    val askAfterBypass: Boolean = true,
    /** Seconds the "continue" choices stay locked after the wall appears. */
    val frictionSeconds: Int = 5,
    /** Heads-up this many minutes before a limit runs out. 0 = off. */
    val warnMinutes: Int = 1,
    /**
     * Each visit to an app with a timer starts with "are you sure?", a short wait and a choice of
     * how long to stay (issue 65). The visit's end asks again or locks the app (issues 66, 67).
     */
    val pauseBeforeOpening: Boolean = false,
    /** Length of that wait, in seconds. Its own value: the wall's [frictionSeconds] is left alone. */
    val pauseSeconds: Int = 10,
    /** Visit lengths offered once the wait is over, in minutes; at most four. */
    val visitOptions: List<Int> = listOf(5, 15, 30),
    /** When a visit runs out: 0 = ask whether to continue (issue 66), else lock the app for this many minutes (issue 67). */
    val lockAfterVisitMin: Int = 0,

    // Weekly review
    val weeklyEnabled: Boolean = true,
    val weekStartsMonday: Boolean = true,
    val reviewHour: Int = 20,
    /**
     * Packages left out of screen time: the home screen's total and the review (issue 31, issue 50).
     * Their own timers still count their time; only the totals leave them out.
     */
    val notCounted: Set<String> = emptySet(),

    // Gestures
    val swipeDownNotifications: Boolean = true,
    val swipeUpSearch: Boolean = true,
    /** Swipe towards the page left of home (finger moves right): the phone's web search. */
    val swipeRightSearch: Boolean = true,
    /** [AppEntry.key] of the app that swipe right opens. "" = the web search. */
    val swipeRightApp: String = "",
    val doubleTapLock: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("v", SCHEMA)
        put("dark", dark)
        put("themeFollowsSystem", themeFollowsSystem)
        put("font", font.name)
        put("textScale", textScale.toDouble())
        put("hideStatusBar", hideStatusBar)
        put("launchAnimation", launchAnimation.name)

        put("clockStyle", clockStyle.name)
        put("splitSide", splitSide.name)
        put("ringMode", ringMode.name)
        put("clockTap", clockTap)
        put("showScreenTime", showScreenTime)
        put("timeFormat", timeFormat.name)
        put("showDate", showDate)
        put("showNextAlarm", showNextAlarm)
        put("showCalendar", showCalendar)
        putCalendarKeys(calendarKeys)
        put("calendarApp", calendarApp)
        put("showWeekStrip", showWeekStrip)
        put("showMusic", showMusic)
        put("musicAutoHide", musicAutoHide)
        put("showNote", showNote)
        put("note", note)
        put("musicApp", musicApp)
        put("noteApp", noteApp)
        put("noteLink", noteLink)
        put("homeAlign", homeAlign.name)
        put("favorites", JSONArray(favorites))
        put("showShortcuts", showShortcuts)
        put("leftShortcut", leftShortcut)
        put("rightShortcut", rightShortcut)

        put("autoKeyboard", autoKeyboard)
        put("autoLaunch", autoLaunch)
        put("showRecentInstalls", showRecentInstalls)
        put("showUsageInDrawer", showUsageInDrawer)
        put("swipeDownCloses", swipeDownCloses)
        put("showAppsBeforeTyping", showAppsBeforeTyping)
        put("drawerSort", drawerSort.name)
        put("hidden", JSONArray(hidden.toList()))
        put("renames", JSONObject(renames))
        put("folders", folders.toJson())

        put("timersEnabled", timersEnabled)
        put("socialDefaultMin", socialDefaultMin)
        put("gameDefaultMin", gameDefaultMin)
        put("videoDefaultMin", videoDefaultMin)
        put("appLimits", JSONObject(appLimits))
        put("allowContinue", allowContinue)
        put("continueOptions", JSONArray(continueOptions))
        put("allowBypass", allowBypass)
        put("askAfterBypass", askAfterBypass)
        put("frictionSeconds", frictionSeconds)
        put("warnMinutes", warnMinutes)
        put("pauseBeforeOpening", pauseBeforeOpening)
        put("pauseSeconds", pauseSeconds)
        put("visitOptions", JSONArray(visitOptions))
        put("lockAfterVisitMin", lockAfterVisitMin)

        put("weeklyEnabled", weeklyEnabled)
        put("weekStartsMonday", weekStartsMonday)
        put("reviewHour", reviewHour)
        put("notCounted", JSONArray(notCounted.toList()))

        put("swipeDownNotifications", swipeDownNotifications)
        put("swipeUpSearch", swipeUpSearch)
        put("swipeRightSearch", swipeRightSearch)
        put("swipeRightApp", swipeRightApp)
        put("doubleTapLock", doubleTapLock)
    }

    companion object {
        /** Tolerant of missing keys, so older saved settings survive app updates. */
        /** Version of the stored settings. Bump it only when an old stored value has to be reinterpreted. */
        const val SCHEMA = 2

        const val MAX_PAUSE_SECONDS = 300
        const val MAX_LOCK_MINUTES = 24 * 60

        fun fromJson(o: JSONObject): Settings {
            val d = Settings()
            val folders = foldersFromJson(o.optJSONArray("folders"))
            return Settings(
                dark = o.optBoolean("dark", d.dark),
                themeFollowsSystem = o.optBoolean("themeFollowsSystem", d.themeFollowsSystem),
                font = enumOr(o.optString("font"), d.font),
                textScale = o.optDouble("textScale", d.textScale.toDouble()).toFloat().coerceIn(0.8f, 1.4f),
                hideStatusBar = o.optBoolean("hideStatusBar", d.hideStatusBar),
                launchAnimation = enumOr(o.optString("launchAnimation"), d.launchAnimation),

                // Schema 2 made the split clock the default, at the owner's request. A ring stored by an
                // older version was the old default, not a choice, so it moves along once; the ring stays
                // one tap away in Settings. A stored "Plain" was a choice and is kept.
                clockStyle = enumOr(o.optString("clockStyle"), d.clockStyle)
                    .let { if (o.optInt("v", 1) < 2 && it == ClockStyle.RING) ClockStyle.SPLIT else it },
                splitSide = enumOr(o.optString("splitSide"), d.splitSide),
                ringMode = enumOr(o.optString("ringMode"), d.ringMode),
                clockTap = o.optString("clockTap", d.clockTap).ifEmpty { d.clockTap },
                showScreenTime = o.optBoolean("showScreenTime", d.showScreenTime),
                timeFormat = enumOr(o.optString("timeFormat"), d.timeFormat),
                showDate = o.optBoolean("showDate", d.showDate),
                showNextAlarm = o.optBoolean("showNextAlarm", d.showNextAlarm),
                showCalendar = o.optBoolean("showCalendar", d.showCalendar),
                calendarKeys = calendarKeysFromJson(o),
                calendarApp = o.optString("calendarApp", d.calendarApp),
                showWeekStrip = o.optBoolean("showWeekStrip", d.showWeekStrip),
                showMusic = o.optBoolean("showMusic", d.showMusic),
                musicAutoHide = o.optBoolean("musicAutoHide", d.musicAutoHide),
                showNote = o.optBoolean("showNote", d.showNote),
                note = o.optString("note", d.note),
                musicApp = o.optString("musicApp", d.musicApp),
                noteApp = o.optString("noteApp", d.noteApp),
                noteLink = o.optString("noteLink", d.noteLink),
                homeAlign = enumOr(o.optString("homeAlign"), d.homeAlign),
                // A pinned folder that is no longer there frees its place.
                favorites = o.optJSONArray("favorites").strings()
                    .filter { key -> folderIdOf(key)?.let { id -> folders.any { it.id == id } } ?: true }
                    .take(MAX_FAVORITES),
                showShortcuts = o.optBoolean("showShortcuts", d.showShortcuts),
                leftShortcut = o.optString("leftShortcut", d.leftShortcut),
                rightShortcut = o.optString("rightShortcut", d.rightShortcut),

                autoKeyboard = o.optBoolean("autoKeyboard", d.autoKeyboard),
                autoLaunch = o.optBoolean("autoLaunch", d.autoLaunch),
                showRecentInstalls = o.optBoolean("showRecentInstalls", d.showRecentInstalls),
                showUsageInDrawer = o.optBoolean("showUsageInDrawer", d.showUsageInDrawer),
                swipeDownCloses = o.optBoolean("swipeDownCloses", d.swipeDownCloses),
                showAppsBeforeTyping = o.optBoolean("showAppsBeforeTyping", d.showAppsBeforeTyping),
                drawerSort = enumOr(o.optString("drawerSort"), d.drawerSort),
                hidden = o.optJSONArray("hidden").strings().toSet(),
                renames = o.optJSONObject("renames").stringMap(),
                folders = folders,

                timersEnabled = o.optBoolean("timersEnabled", d.timersEnabled),
                socialDefaultMin = o.optInt("socialDefaultMin", d.socialDefaultMin),
                gameDefaultMin = o.optInt("gameDefaultMin", d.gameDefaultMin),
                videoDefaultMin = o.optInt("videoDefaultMin", d.videoDefaultMin),
                appLimits = o.optJSONObject("appLimits").intMap(),
                allowContinue = o.optBoolean("allowContinue", d.allowContinue),
                continueOptions = o.optJSONArray("continueOptions").ints().ifEmpty { d.continueOptions },
                allowBypass = o.optBoolean("allowBypass", d.allowBypass),
                askAfterBypass = o.optBoolean("askAfterBypass", d.askAfterBypass),
                frictionSeconds = o.optInt("frictionSeconds", d.frictionSeconds),
                warnMinutes = o.optInt("warnMinutes", d.warnMinutes),
                pauseBeforeOpening = o.optBoolean("pauseBeforeOpening", d.pauseBeforeOpening),
                pauseSeconds = o.optInt("pauseSeconds", d.pauseSeconds).coerceIn(0, MAX_PAUSE_SECONDS),
                visitOptions = o.optJSONArray("visitOptions").ints().distinct().sorted().take(4).ifEmpty { d.visitOptions },
                lockAfterVisitMin = o.optInt("lockAfterVisitMin", d.lockAfterVisitMin).coerceIn(0, MAX_LOCK_MINUTES),

                weeklyEnabled = o.optBoolean("weeklyEnabled", d.weeklyEnabled),
                weekStartsMonday = o.optBoolean("weekStartsMonday", d.weekStartsMonday),
                reviewHour = o.optInt("reviewHour", d.reviewHour).coerceIn(0, 23),
                notCounted = o.optJSONArray("notCounted").strings().toSet(),

                swipeDownNotifications = o.optBoolean("swipeDownNotifications", d.swipeDownNotifications),
                swipeUpSearch = o.optBoolean("swipeUpSearch", d.swipeUpSearch),
                swipeRightSearch = o.optBoolean("swipeRightSearch", d.swipeRightSearch),
                swipeRightApp = o.optString("swipeRightApp", d.swipeRightApp),
                doubleTapLock = o.optBoolean("doubleTapLock", d.doubleTapLock),
            )
        }

        private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: fallback

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotEmpty() } }

        private fun JSONArray?.ints(): List<Int> =
            if (this == null) emptyList() else (0 until length()).map { optInt(it) }.filter { it > 0 }

        private fun JSONObject?.stringMap(): Map<String, String> {
            if (this == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (k in keys()) optString(k).takeIf { it.isNotEmpty() }?.let { out[k] = it }
            return out
        }

        private fun JSONObject?.intMap(): Map<String, Int> {
            if (this == null) return emptyMap()
            val out = LinkedHashMap<String, Int>()
            for (k in keys()) out[k] = optInt(k, 0)
            return out
        }
    }
}

/**
 * What the right half of the split clock shows: the calendar when it is on and chosen (or when
 * screen time, the other choice, is switched off), else screen time; null when neither is on, and
 * the split clock is then the time alone.
 */
fun Settings.splitShows(): SplitSide? = when {
    showCalendar && (splitSide == SplitSide.CALENDAR || !showScreenTime) -> SplitSide.CALENDAR
    showScreenTime -> SplitSide.SCREEN_TIME
    else -> null
}

/** [splitSide] chosen from the home screen or settings; the section it names is switched on with it. */
fun Settings.withSplitSide(side: SplitSide): Settings =
    copy(splitSide = side, showCalendar = showCalendar || side == SplitSide.CALENDAR, showScreenTime = showScreenTime || side == SplitSide.SCREEN_TIME)

/** Whether the black theme is the one to draw, given whether the phone is in dark mode right now. */
/**
 * Whether anything switched on needs usage access: screen time on the home screen, app timers or
 * the weekly review. With all three off Focus is a plain launcher, and asking for the permission
 * would only nag (issue 69).
 */
fun Settings.needsUsageAccess(): Boolean = showScreenTime || timersEnabled || weeklyEnabled

fun Settings.darkFor(systemDark: Boolean): Boolean = if (themeFollowsSystem) systemDark else dark
