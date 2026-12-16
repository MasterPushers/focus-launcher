package com.focus.launcher.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import java.time.LocalDate

/** Where an app's daily limit comes from. */
enum class LimitSource { APP, SOCIAL_DEFAULT, GAME_DEFAULT, VIDEO_DEFAULT }

data class AppLimit(val minutes: Int, val source: LimitSource) {
    val millis: Long get() = minutes * 60_000L
}

/** How often the wall came up over some days, and what the user did about it. */
data class LimitStats(
    val blocked: Int = 0,
    val continued: Int = 0,
    val continuedMinutes: Int = 0,
    val bypassed: Int = 0,
    /** Visits made longer when their time was up ("pause before opening"). Not a pass over the daily limit. */
    val extended: Int = 0,
) {
    operator fun plus(o: LimitStats) = LimitStats(
        blocked + o.blocked, continued + o.continued, continuedMinutes + o.continuedMinutes, bypassed + o.bypassed,
        extended + o.extended,
    )
}

/**
 * Decides which apps are limited and remembers the short-lived exceptions the user grants from the
 * wall: "continue for N minutes" and "ignore the limit today". Also keeps a small per-day tally of
 * those decisions for the weekly review.
 */
class LimitManager(
    context: Context,
    private val settings: SettingsStore,
    private val apps: AppRepository,
) {
    private val state = context.getSharedPreferences("focus_limit_state", Context.MODE_PRIVATE)
    private val log = context.getSharedPreferences("focus_limit_log", Context.MODE_PRIVATE)

    /** The limit that applies to [pkg] right now, or null when the app is free to use. */
    fun limitFor(pkg: String, s: Settings = settings.value): AppLimit? {
        if (!s.timersEnabled || !apps.canLimit(pkg)) return null
        s.appLimits[pkg]?.let { own -> return if (own > 0) AppLimit(own, LimitSource.APP) else null }
        return when (apps.categoryOf(pkg)) {
            AppCategory.SOCIAL -> s.socialDefaultMin.takeIf { it > 0 }?.let { AppLimit(it, LimitSource.SOCIAL_DEFAULT) }
            AppCategory.GAME -> s.gameDefaultMin.takeIf { it > 0 }?.let { AppLimit(it, LimitSource.GAME_DEFAULT) }
            AppCategory.VIDEO -> s.videoDefaultMin.takeIf { it > 0 }?.let { AppLimit(it, LimitSource.VIDEO_DEFAULT) }
            // Communication tools and apps Focus is unsure about are never limited on its own initiative.
            AppCategory.COMMUNICATION, AppCategory.UNSURE, AppCategory.OTHER -> null
        }
    }

    /** The limit [pkg] would fall back to if its own setting were cleared. */
    fun categoryDefaultFor(pkg: String, s: Settings = settings.value): AppLimit? =
        limitFor(pkg, s.copy(appLimits = s.appLimits - pkg))

    // ---- exceptions granted from the wall ---------------------------------------------------

    fun extensionUntil(pkg: String): Long = state.getLong("ext_$pkg", 0L)

    fun isBypassedToday(pkg: String): Boolean = state.getString("bypass_$pkg", null) == LocalDate.now().toString()

    /** True when [pkg] may run regardless of its usage: inside a "continue" window or bypassed today. */
    fun hasFreePass(pkg: String, now: Long = System.currentTimeMillis()): Boolean =
        isBypassedToday(pkg) || now < extensionUntil(pkg)

    fun grantExtension(pkg: String, minutes: Int) {
        state.edit { putLong("ext_$pkg", System.currentTimeMillis() + minutes * 60_000L) }
        record(pkg) { it.copy(continued = it.continued + 1, continuedMinutes = it.continuedMinutes + minutes) }
    }

    fun bypassToday(pkg: String) {
        state.edit { putString("bypass_$pkg", LocalDate.now().toString()) }
        record(pkg) { it.copy(bypassed = it.bypassed + 1) }
    }

    fun recordBlocked(pkg: String) = record(pkg) { it.copy(blocked = it.blocked + 1) }

    /**
     * The app the user has just agreed to open although its limit is ignored for today. It spares
     * them a second question from the timer service for the same visit; the service forgets it
     * again when they go back to a home screen or the screen turns off. Not persisted on purpose.
     */
    @Volatile
    var sessionConsent: String? = null

    /** True when opening [pkg] should be confirmed first: its limit was ignored for today. */
    fun needsConsent(pkg: String, s: Settings = settings.value): Boolean = s.askAfterBypass && isBypassedToday(pkg)

    /** Drops "continue" windows, bypasses, visits and locks when the user edits a limit, so the change bites at once. */
    fun clearPasses(pkg: String) {
        state.edit {
            remove("ext_$pkg")
            remove("bypass_$pkg")
            remove("visit_$pkg")
            remove("visitmin_$pkg")
            remove("lock_$pkg")
        }
        if (sessionConsent == pkg) sessionConsent = null
    }

    // ---- visits ("pause before opening", issues 65-67; see VisitRules) -------------------------

    /** When the running visit to [pkg] ends; 0 or a past moment when none is running. */
    fun visitUntil(pkg: String): Long = state.getLong("visit_$pkg", 0L)

    /** Length in minutes of the last visit chosen for [pkg]. */
    fun visitMinutes(pkg: String): Int = state.getInt("visitmin_$pkg", 0)

    /** When the lock after a visit to [pkg] runs out; 0 or a past moment when it is not locked. */
    fun lockedUntil(pkg: String): Long = state.getLong("lock_$pkg", 0L)

    fun startVisit(pkg: String, minutes: Int, now: Long = System.currentTimeMillis()) {
        state.edit {
            putLong("visit_$pkg", now + minutes * 60_000L)
            putInt("visitmin_$pkg", minutes)
        }
    }

    /** "Continue for N minutes" when a visit is up: a new visit from now, counted for the weekly review. */
    fun extendVisit(pkg: String, minutes: Int) {
        startVisit(pkg, minutes)
        record(pkg) { it.copy(extended = it.extended + 1) }
    }

    fun lockFor(pkg: String, minutes: Int, now: Long = System.currentTimeMillis()) {
        state.edit {
            putLong("lock_$pkg", now + minutes * 60_000L)
            remove("visit_$pkg")
        }
    }

    /** What a visit to [pkg] calls for now; [inFrontSince] as in [VisitRules.decide]. */
    fun visitStep(
        pkg: String,
        s: Settings = settings.value,
        now: Long = System.currentTimeMillis(),
        inFrontSince: Long = now,
    ): VisitStep = VisitRules.decide(now, s.pauseBeforeOpening, visitUntil(pkg), lockedUntil(pkg), inFrontSince)

    // ---- tally for the weekly review --------------------------------------------------------

    @Synchronized
    private fun record(pkg: String, change: (LimitStats) -> LimitStats) {
        val day = LocalDate.now().toString()
        val json = try {
            JSONObject(log.getString(day, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        val next = change(json.optJSONObject(pkg).toStats())
        json.put(pkg, JSONObject().apply {
            put("b", next.blocked)
            put("c", next.continued)
            put("m", next.continuedMinutes)
            put("x", next.bypassed)
            put("e", next.extended)
        })
        log.edit { putString(day, json.toString()) }
    }

    /** Per-package tallies summed over [from]..[to] inclusive. */
    fun stats(from: LocalDate, to: LocalDate): Map<String, LimitStats> {
        val out = HashMap<String, LimitStats>()
        var d = from
        while (!d.isAfter(to)) {
            val raw = log.getString(d.toString(), null)
            if (raw != null) {
                try {
                    val json = JSONObject(raw)
                    for (pkg in json.keys()) {
                        out[pkg] = (out[pkg] ?: LimitStats()) + json.optJSONObject(pkg).toStats()
                    }
                } catch (_: Exception) {
                }
            }
            d = d.plusDays(1)
        }
        return out
    }

    fun prune(olderThan: LocalDate) {
        log.edit {
            for (key in log.all.keys) {
                val date = try {
                    LocalDate.parse(key)
                } catch (_: Exception) {
                    null
                }
                if (date != null && date.isBefore(olderThan)) remove(key)
            }
        }
    }

    private fun JSONObject?.toStats(): LimitStats =
        if (this == null) LimitStats() else LimitStats(optInt("b"), optInt("c"), optInt("m"), optInt("x"), optInt("e"))
}
