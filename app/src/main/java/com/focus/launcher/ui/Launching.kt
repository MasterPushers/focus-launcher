package com.focus.launcher.ui

import android.app.Activity
import android.app.ActivityOptions
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import com.focus.launcher.BlockActivity
import com.focus.launcher.Graph
import com.focus.launcher.VisitActivity
import com.focus.launcher.data.AppEntry
import com.focus.launcher.data.AppLimit
import com.focus.launcher.data.LaunchAnimation
import com.focus.launcher.data.VisitStep
import com.focus.launcher.data.isShortcutKey
import com.focus.launcher.ui.block.VisitCard
import com.focus.launcher.util.Perms
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * How a newly opened app arrives. "Fast" lets it cover the screen from its very first frame: it
 * starts at 94% size, already over the whole display, and settles into place while fading in.
 *
 * Why this and not a custom fade: since Android 13 the system ignores resource animations
 * (`makeCustomAnimation`) when the transition opens another *task*, which is what starting an app
 * from a launcher is. The built-in scale-up and clip-reveal types are still honoured. Clip-reveal
 * (growing out of the tapped row) was tried first; it hides most of the new app for the first half
 * of the animation, so launches felt late, worst of all from the clock ring at the top.
 */
fun launchOptions(context: Context): Bundle? {
    if (Graph.settings.value.launchAnimation == LaunchAnimation.SYSTEM) return null
    val view = (context as? Activity)?.window?.decorView ?: return null
    val width = view.width
    val height = view.height
    if (width <= 0 || height <= 0) return null
    val insetX = (width * 0.03f).toInt()
    val insetY = (height * 0.03f).toInt()
    return ActivityOptions.makeScaleUpAnimation(view, insetX, insetY, width - insetX * 2, height - insetY * 2).toBundle()
}

/**
 * Starts an app from the launcher, passing the daily timers on the way:
 *  - an app whose time for today is used never opens at all: the wall is shown in its place;
 *  - an app whose limit was ignored for today opens only after the user confirms, every time;
 *  - with "pause before opening" on, an app with a timer asks how long this visit is to be, and
 *    one locked after a visit stays shut (issues 65, 67). See [openVisit].
 * This gate needs only usage access, so timers keep working from the launcher even while the
 * accessibility service is switched off.
 */
fun launchApp(context: Context, scope: CoroutineScope, entry: AppEntry) {
    val limits = Graph.limits
    val pkg = entry.packageName
    val limit = limits.limitFor(pkg)
    if (limit == null) {
        start(context, entry)
        return
    }
    // Locked after a visit: before the daily limit, whose wall would offer a way around the lock.
    if (limits.visitStep(pkg) == VisitStep.LOCKED) {
        context.startActivity(VisitActivity.intent(context, VisitCard.LOCKED, pkg, overApp = false, appKey = entry.key))
        return
    }
    if (!Graph.usage.hasAccess()) {
        openVisit(context, entry, limit, usedMs = -1L)
        return
    }
    if (limits.isBypassedToday(pkg)) {
        if (limits.needsConsent(pkg)) {
            val used = Graph.usage.today.value?.perApp?.get(pkg) ?: 0L
            context.startActivity(
                BlockActivity.intent(context, pkg, used, limit.minutes, midSession = false, appKey = entry.key, consent = true),
                launchOptions(context),
            )
        } else {
            start(context, entry)
        }
        return
    }
    // Inside a "continue" window the minutes were chosen on the wall: no visit card on top.
    if (limits.hasFreePass(pkg)) {
        start(context, entry)
        return
    }
    // Most taps on a limited app are nowhere near its limit. The numbers from the last refresh,
    // plus every second that has passed since (the most the app could have gained), prove that
    // without touching the usage log, so the app opens instantly.
    val known = Graph.usage.today.value
    if (known != null && known.date == LocalDate.now()) {
        val worstCase = (known.perApp[pkg] ?: 0L) + Graph.usage.todayAgeMs() + 5_000
        if (worstCase < limit.millis) {
            openVisit(context, entry, limit, usedMs = known.perApp[pkg] ?: 0L)
            return
        }
    }
    scope.launch {
        val used = withContext(Dispatchers.IO) { Graph.usage.usageTodayMs(pkg, maxAgeMs = 2_000) }
        if (used >= limit.millis) {
            limits.recordBlocked(pkg)
            context.startActivity(
                BlockActivity.intent(context, pkg, used, limit.minutes, midSession = false, appKey = entry.key),
                launchOptions(context),
            )
        } else {
            openVisit(context, entry, limit, used)
        }
    }
}

/**
 * The app is within today's limit: it opens, unless "pause before opening" is on and no visit is
 * running. Then the visit card asks first; choosing how long starts the visit and the app
 * (`VisitActivity`). Inside a running visit the app opens at once: coming back needs no new pause.
 */
private fun openVisit(context: Context, entry: AppEntry, limit: AppLimit, usedMs: Long) {
    if (Graph.limits.visitStep(entry.packageName) != VisitStep.PAUSE) {
        start(context, entry)
        return
    }
    val left = if (usedMs >= 0) (limit.millis - usedMs).coerceAtLeast(0L) else -1L
    context.startActivity(VisitActivity.intent(context, VisitCard.PAUSE, entry.packageName, overApp = false, appKey = entry.key, leftMs = left))
}

/**
 * Searches the web for [query], typed in the drawer (issue 31): the phone's web search app takes
 * it (the default browser where that is what handles web searches), else its search box, else the
 * results page in whichever browser handles links.
 */
fun searchWebFor(context: Context, query: String) {
    val q = query.trim()
    if (q.isEmpty()) return openWebSearch(context)
    val ok = Perms.start(
        context,
        Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q),
        Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).putExtra(SearchManager.QUERY, q),
        Intent(Intent.ACTION_VIEW, "https://www.google.com/search?q=${Uri.encode(q)}".toUri()),
        options = launchOptions(context),
    )
    if (!ok) Toast.makeText(context, "No search app found", Toast.LENGTH_SHORT).show()
}

/**
 * The phone's web search box (the Google app where there is one). Used when swipe right is set to
 * the web search. If no search app opens, the Google page opens in whichever browser handles links.
 */
fun openWebSearch(context: Context) {
    val candidates = buildList {
        add(Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).setPackage("com.google.android.googlequicksearchbox"))
        add(Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH))
        firefoxSearch(context)?.let(::add)
        add(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, ""))
        add(Intent(Intent.ACTION_VIEW, "https://www.google.com/".toUri()))
    }
    val ok = Perms.start(context, *candidates.toTypedArray(), options = launchOptions(context))
    if (!ok) Toast.makeText(context, "No search app found", Toast.LENGTH_SHORT).show()
}

/**
 * Firefox and its forks take a web search with no words by opening on their home page, with the
 * keyboard down (issue 33). Their own "new tab" intent, the one their launcher shortcut sends,
 * opens the search field with the keyboard up. Used when the browser that would take the web
 * search is one of them, whatever its package (Firefox, Beta, Nightly, Fennec, IronFox, …).
 */
private fun firefoxSearch(context: Context): Intent? {
    val pm = context.packageManager
    fun handler(intent: Intent) = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    // "android" is the chooser: no default for web searches, so the default browser decides.
    val browser = handler(Intent(Intent.ACTION_WEB_SEARCH)).takeUnless { it == null || it == "android" }
        ?: handler(Intent(Intent.ACTION_VIEW, "https://".toUri()))
        ?: return null
    return Intent("org.mozilla.fenix.OPEN_TAB").setClassName(browser, "org.mozilla.fenix.IntentReceiverActivity")
        .takeIf { it.resolveActivity(pm) != null }
}

/**
 * What the wall or the visit card opens once it says yes: the app or the app's shortcut that was
 * tapped ([appKey]), else the app of [pkg].
 */
fun launchTarget(appKey: String?, pkg: String): AppEntry? =
    appKey?.let { if (isShortcutKey(it)) Graph.shortcuts.byKey(it) else Graph.apps.byKey(it) } ?: Graph.apps.byPackage(pkg)

/**
 * Opens [entry] right now, no questions asked. Used once the gate (or the wall) has said yes. An
 * app's shortcut (issue 14) opens the shortcut; its app's timer has already been passed.
 */
fun start(context: Context, entry: AppEntry) {
    val began = SystemClock.uptimeMillis()
    val ok = if (isShortcutKey(entry.key)) Graph.shortcuts.start(entry, launchOptions(context))
    else Graph.apps.launch(entry, options = launchOptions(context))
    // One line per launch: how long the launcher itself took to hand the request to Android.
    // `adb logcat -s FocusLaunch` shows it next to the system's own "Displayed ... +NNNms".
    Log.i("FocusLaunch", "${entry.packageName} requested in ${SystemClock.uptimeMillis() - began} ms")
    if (!ok) Toast.makeText(context, "Couldn't open ${entry.label}", Toast.LENGTH_SHORT).show()
}
