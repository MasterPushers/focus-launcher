package com.focus.launcher.data

/**
 * Which apps are still on screen, read from the usage log.
 *
 * Normally an app is paused the moment another one comes up. In split-screen and in pop-up
 * windows both stay resumed, and only the one opened last tells the timer service about itself
 * (issue 60: a limited app kept beside another one ran past its limit).
 */
object OnScreen {
    // The values of android.app.usage.UsageEvents.Event, so the rule runs on the plain JVM in tests.
    const val RESUMED = 1 // ACTIVITY_RESUMED
    const val PAUSED = 2 // ACTIVITY_PAUSED
    const val SCREEN_OFF = 16 // SCREEN_NON_INTERACTIVE

    /**
     * Whether [pkg] still has an activity resumed at the end of [events] (type, package), read in
     * order from a moment before it came up. Counted per package, as [ForegroundTracker] does,
     * because one app can have several activities resumed at a time. Screen off ends everything.
     */
    fun still(events: Sequence<Pair<Int, String>>, pkg: String): Boolean {
        var open = 0
        for ((type, name) in events) {
            when {
                type == SCREEN_OFF -> open = 0
                name != pkg -> Unit
                type == RESUMED -> open++
                type == PAUSED -> open = (open - 1).coerceAtLeast(0)
            }
        }
        return open > 0
    }
}
