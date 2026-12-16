package com.focus.launcher.data

/** What a visit to an app with a timer calls for, right now. */
enum class VisitStep {
    /** Nothing to ask: the pause is off, or a visit is running. */
    OPEN,

    /** No visit is running: "are you sure?", the wait, then how long to stay (issue 65). */
    PAUSE,

    /** The visit ran out while the app was in front: ask again (issue 66) or lock it (issue 67). */
    ENDED,

    /** Locked after a visit: the app stays shut until the lock runs out (issue 67). */
    LOCKED,
}

/**
 * Visits, with "pause before opening" on. A visit is the stretch of minutes chosen before an app
 * with a timer opens. It is a wall-clock window: leaving the app and coming back inside it needs no
 * new pause. When it runs out with the app in front, Focus asks whether to continue, or sends the
 * user home and locks the app for a while, as set.
 *
 * Pure, so it can be unit-tested. [LimitManager] keeps the windows; the launch gate
 * (`ui/Launching.kt`) and the timer service act on the answer. The daily limit is not decided
 * here: its wall comes first wherever it applies, and its passes ("continue", "ignore for today")
 * put visits aside.
 */
object VisitRules {
    /** A window further ahead than this was written before the clock was moved back: not trusted. */
    const val MAX_AHEAD_MS = 24 * 60 * 60_000L

    /** True while a window that closes at [until] is open. */
    fun running(now: Long, until: Long): Boolean = now < until && until - now <= MAX_AHEAD_MS

    /**
     * @param inFrontSince when the app came to the front. A visit that ran out after that moment
     *   ran out in use: [VisitStep.ENDED]. One that ran out before is simply over, and the next
     *   visit starts with a pause. When the app is being opened, leave it at [now].
     */
    fun decide(
        now: Long,
        pauseOn: Boolean,
        visitUntil: Long,
        lockedUntil: Long,
        inFrontSince: Long = now,
    ): VisitStep = when {
        !pauseOn -> VisitStep.OPEN
        running(now, lockedUntil) -> VisitStep.LOCKED
        running(now, visitUntil) -> VisitStep.OPEN
        visitUntil in (inFrontSince + 1)..now -> VisitStep.ENDED
        else -> VisitStep.PAUSE
    }

    /** Whole minutes until [until], rounded up, so a lock never reads "0 more minutes" while it holds. */
    fun minutesLeft(now: Long, until: Long): Int = (((until - now).coerceAtLeast(0) + 59_999) / 60_000).toInt()
}
