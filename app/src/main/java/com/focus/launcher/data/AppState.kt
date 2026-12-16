package com.focus.launcher.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalDate

/**
 * What a new user cannot guess, taught where it happens: one line on the home screen at a time,
 * gone the moment the thing has been done once (or the line is tapped away), then the next.
 * A new gesture or hidden feature gets its line here.
 */
enum class Tip(val gesture: String, val result: String) {
    // Two or three words each side, so that a tip is one glance and fits one line on any phone.
    SWIPE_LEFT("Swipe left", "all apps"),
    APP_MENU("Long-press an app", "pin, timer, hide"),
    SWIPE_UP("Swipe up", "search apps"),
    SWIPE_RIGHT("Swipe right", "web search"),
    SWIPE_DOWN("Swipe down", "notifications"),
    CLOCK("Long-press the clock", "set its tap"),
    SCREEN_TIME("Tap screen time", "your day"),
    FAST_APPS("Hold a fast app", "drag to reorder"),
    CORNERS("Long-press a bottom corner", "change it"),
    SECTIONS("Tap here", "add calendar, music, note"),
    /** Only shown while the calendar under the clock, music or note is on; see `HomeScreen`. */
    SECTION_APPS("Long-press a section", "pick its app"),
    SETTINGS("Long-press empty space", "settings"),
    // Last on purpose: it turns the screen off, which would cut any tip after it short.
    DOUBLE_TAP("Double tap empty space", "lock"),
}

/** Small bits of launcher state that are not preferences: review reminders and reflection notes. */
class AppState(context: Context) {
    private val prefs = context.getSharedPreferences("focus_state", Context.MODE_PRIVATE)
    private val settingsExisted = context.getSharedPreferences("focus_settings", Context.MODE_PRIVATE).contains("settings_json")

    private val _pendingReview = MutableStateFlow(readDate(KEY_PENDING))
    /** Start date of a week whose review is waiting to be opened; shown as a line on the home screen. */
    val pendingReview: StateFlow<LocalDate?> = _pendingReview

    /** Start date of the most recent week the user has already been told about. */
    var lastAnnouncedWeek: LocalDate?
        get() = readDate(KEY_ANNOUNCED)
        set(value) = prefs.edit { putString(KEY_ANNOUNCED, value?.toString()) }

    /**
     * The introduction is for someone new. An install that already has saved settings when this
     * first ships is not new: it is never shown there unasked.
     */
    var tutorialSeen: Boolean
        get() = prefs.getBoolean(KEY_TUTORIAL, settingsExisted)
        set(value) = prefs.edit { putBoolean(KEY_TUTORIAL, value) }

    private val _tip = MutableStateFlow(Tip.entries.getOrNull(prefs.getInt(KEY_TIP, if (settingsExisted) Tip.entries.size else 0)))
    /** The one tip showing on the home screen right now; null once all have been done or skipped. */
    val tip: StateFlow<Tip?> = _tip

    /** The user just did [what]. If that is what the current tip teaches, the next one takes its place. */
    fun did(what: Tip) {
        if (_tip.value == what) nextTip()
    }

    fun nextTip() {
        setTip((_tip.value ?: return).ordinal + 1)
    }

    fun restartTips() = setTip(0)

    private fun setTip(index: Int) {
        prefs.edit { putInt(KEY_TIP, index) }
        _tip.value = Tip.entries.getOrNull(index)
    }

    private val _appsFound = MutableStateFlow(prefs.getBoolean(KEY_APPS_FOUND, false))
    /**
     * The app list has been opened at least once. Until then an empty home screen says how to get
     * there and how to pin an app; after that it stays empty, as its owner wants it (issue 60).
     */
    val appsFound: StateFlow<Boolean> = _appsFound

    fun foundApps() {
        if (_appsFound.value) return
        prefs.edit { putBoolean(KEY_APPS_FOUND, true) }
        _appsFound.value = true
    }

    private val _noteWritten = MutableStateFlow(prefs.getBoolean(KEY_NOTE_WRITTEN, false))
    /** A note has been saved once: "Tap to write a note" has taught what it had to (issue 19). */
    val noteWritten: StateFlow<Boolean> = _noteWritten

    fun wroteNote() {
        if (_noteWritten.value) return
        prefs.edit { putBoolean(KEY_NOTE_WRITTEN, true) }
        _noteWritten.value = true
    }

    fun setPendingReview(weekStart: LocalDate?) {
        prefs.edit { putString(KEY_PENDING, weekStart?.toString()) }
        _pendingReview.value = weekStart
    }

    /** The one-line intention the user wrote at the end of a weekly review. */
    fun intention(weekStart: LocalDate): String = prefs.getString("intention_$weekStart", "") ?: ""

    fun setIntention(weekStart: LocalDate, text: String) {
        prefs.edit { putString("intention_$weekStart", text.trim()) }
    }

    private fun readDate(key: String): LocalDate? = try {
        prefs.getString(key, null)?.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val KEY_TUTORIAL = "tutorial_seen"
        const val KEY_TIP = "tip_index"
        const val KEY_PENDING = "pending_review_week"
        const val KEY_ANNOUNCED = "last_announced_week"
        const val KEY_APPS_FOUND = "apps_found"
        const val KEY_NOTE_WRITTEN = "note_written"
    }
}
