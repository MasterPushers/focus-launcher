package com.focus.launcher.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.focus.launcher.BlockActivity
import com.focus.launcher.Graph
import com.focus.launcher.data.AppLimit
import com.focus.launcher.data.CustomTabCredit
import com.focus.launcher.util.formatMinutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Enforces app timers while an app is in use.
 *
 * The service only listens for window changes to learn which app is in front (it cannot read
 * window content). When a limited app comes up, it asks the usage log how much of today's
 * allowance is left and sets a timer for exactly that long. When the timer fires the numbers are
 * re-read, and only if the allowance is truly gone does the wall ([BlockActivity]) go up.
 *
 * Being a system-bound accessibility service is also what permits starting that activity from
 * the background, and what keeps the process alive while another app is on screen.
 *
 * Split-screen and pop-up windows keep two apps on screen, and only the one opened last raises a
 * window event. A limited app left beside it is watched separately ([beside], issue 60).
 */
class FocusAccessibilityService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private val activityCache = LruCache<String, Boolean>(256)
    private val tabs = CustomTabCredit { Graph.apps.isHomeApp(it) || it == packageName }

    private var currentPkg: String? = null
    private var sessionStart = 0L

    /** Bumped on every foreground change so results of slow lookups for an old app are dropped. */
    private var generation = 0

    private val check = Runnable { evaluate() }
    private var warn: Runnable? = null

    /**
     * A limited app still on screen beside the one in front: [since] it came to the front, and the
     * moment another app joined it ([coveredAt]). From then on the usage log stops counting it (it
     * counts the app opened last), so its time beside the other app is added here.
     */
    private data class Beside(val since: Long, val coveredAt: Long)

    private val beside = HashMap<String, Beside>()
    private val besideCheck = Runnable { checkBeside() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    cancelTimers()
                    clearBeside()
                    Graph.limits.sessionConsent = null // the next unlock is a new visit
                }
                // After unlocking, the same app is back in front without a fresh window event.
                Intent.ACTION_USER_PRESENT -> evaluate()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "connected")
        instance = this
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        // Keyboards, dialogs, the notification shade and toasts also raise this event.
        // Only a real activity means the foreground app changed.
        if (!isActivity(pkg, cls)) return
        // Back on a home screen: the visit the user agreed to is over. (Focus's own wall is in
        // this package too, and is of course not a home screen.)
        if (Graph.limits.sessionConsent != null && cls != BlockActivity::class.java.name && Graph.apps.isHomeApp(pkg)) {
            Graph.limits.sessionConsent = null
        }
        // A browser's Custom Tab belongs to the app that opened it (issue 51): its time counts for
        // that app, so that app's timer keeps running instead of the browser's.
        val front = tabs.resumed(pkg, cls, System.currentTimeMillis())
        if (front == currentPkg) return
        val previous = currentPkg
        val previousSince = sessionStart
        val now = System.currentTimeMillis()
        currentPkg = front
        sessionStart = now
        generation++
        beside.remove(front)
        if (cls != BlockActivity::class.java.name && Graph.apps.isHomeApp(front)) {
            clearBeside() // home: nothing is left on screen beside anything
        } else if (previous != null && front != packageName && previous != packageName && !Graph.apps.isHomeApp(previous)) {
            watchBeside(previous, previousSince, now)
        }
        evaluate()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        if (instance === this) instance = null
        cancelTimers()
        clearBeside()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
    }

    private fun isActivity(pkg: String, cls: String): Boolean {
        val key = "$pkg/$cls"
        activityCache.get(key)?.let { return it }
        val result = try {
            packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        activityCache.put(key, result)
        return result
    }

    private fun cancelTimers() {
        main.removeCallbacks(check)
        warn?.let(main::removeCallbacks)
        warn = null
    }

    private fun clearBeside() {
        beside.clear()
        main.removeCallbacks(besideCheck)
    }

    /**
     * [pkg] just lost the front to another app. Normally it was paused; if the usage log says it is
     * still resumed a moment later, it shares the screen and its limit is watched from here.
     */
    private fun watchBeside(pkg: String, since: Long, coveredAt: Long) {
        if (Graph.limits.limitFor(pkg) == null) return
        main.postDelayed({
            if (currentPkg == pkg) return@postDelayed
            Graph.scope.launch(Dispatchers.IO) {
                val still = Graph.usage.isStillOnScreen(pkg, since - 2_000)
                main.post {
                    if (!still || currentPkg == pkg) return@post
                    Log.i(TAG, "$pkg: still on screen beside $currentPkg")
                    beside[pkg] = Beside(since, coveredAt)
                    checkBeside()
                }
            }
        }, BESIDE_GRACE_MS)
    }

    /** Looks at every app on screen beside the one in front: blocks the ones out of time, waits for the rest. */
    private fun checkBeside() {
        main.removeCallbacks(besideCheck)
        if (beside.isEmpty()) return
        val watched = beside.toMap()
        Graph.scope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val gone = ArrayList<String>()
            val due = ArrayList<Triple<String, Long, AppLimit>>()
            var next = Long.MAX_VALUE
            for ((pkg, b) in watched) {
                val limits = Graph.limits
                val limit = limits.limitFor(pkg)
                if (limit == null || limits.isBypassedToday(pkg) || !Graph.usage.isStillOnScreen(pkg, b.since - 2_000)) {
                    gone += pkg
                    continue
                }
                val passUntil = limits.extensionUntil(pkg)
                if (now < passUntil) {
                    next = minOf(next, passUntil - now + 250)
                    continue
                }
                val used = Graph.usage.usageTodayMs(pkg) + (now - b.coveredAt)
                val remaining = limit.millis - used
                if (remaining <= 0) due += Triple(pkg, used, limit) else next = minOf(next, remaining + 300)
            }
            main.post {
                for (pkg in gone) if (beside[pkg] == watched[pkg]) beside.remove(pkg)
                for ((pkg, used, limit) in due) {
                    if (beside[pkg] != watched[pkg]) continue
                    // The wall is already up: look again once it has been dealt with.
                    if (currentPkg == packageName) next = minOf(next, 5_000L) else block(pkg, used, limit)
                }
                if (beside.isNotEmpty()) main.postDelayed(besideCheck, if (next == Long.MAX_VALUE) 60_000L else next.coerceAtLeast(1_500))
            }
        }
    }

    /** Works out what, if anything, has to happen for the app that is in front right now. */
    private fun evaluate() {
        cancelTimers()
        val pkg = currentPkg ?: return
        if (pkg == packageName) return
        val limits = Graph.limits
        val limit = limits.limitFor(pkg) ?: return
        if (limits.isBypassedToday(pkg)) {
            // Ignored for today, but each visit still needs a yes. Opened from Focus, the launcher
            // has already asked; opened from a notification or recents, this is where it happens.
            if (limits.needsConsent(pkg) && limits.sessionConsent != pkg) askConsent(pkg, limit)
            return
        }

        val now = System.currentTimeMillis()
        val passUntil = limits.extensionUntil(pkg)
        if (now < passUntil) {
            // Inside a "continue for N minutes" window: look again the moment it closes.
            main.postDelayed(check, passUntil - now + 250)
            return
        }

        val gen = generation
        val since = sessionStart - 2_000
        // Shared pool: the service keeps no thread of its own alive between the rare look-ups.
        Graph.scope.launch(Dispatchers.IO) {
            val used = Graph.usage.usageTodayMs(pkg)
            val remaining = limit.millis - used
            // About to block: confirm with the usage log that this app really is still in front.
            val actuallyInFront = if (remaining <= 0) Graph.usage.lastResumedPackage(since) else null
            main.post {
                if (gen != generation || currentPkg != pkg) {
                    Log.i(TAG, "$pkg: result dropped, $currentPkg is in front now")
                    return@post
                }
                when {
                    remaining > 0 -> scheduleFor(pkg, remaining)
                    actuallyInFront != null && actuallyInFront != pkg && actuallyInFront != packageName -> {
                        // We missed a switch; follow the usage log instead of blocking the wrong app.
                        currentPkg = actuallyInFront
                        sessionStart = System.currentTimeMillis()
                        generation++
                        evaluate()
                    }
                    else -> block(pkg, used, limit)
                }
            }
        }
    }

    /** Arms the timer for the moment today's allowance runs out, plus an optional heads-up before it. */
    private fun scheduleFor(pkg: String, remaining: Long) {
        // One line per visit to a limited app: `adb logcat -s FocusTimer` shows what the service decided.
        Log.i(TAG, "$pkg: wall in ${remaining / 1000} s")
        main.postDelayed(check, remaining.coerceAtLeast(1_500) + 300)
        val warnMs = Graph.settings.value.warnMinutes * 60_000L
        if (warnMs > 0 && remaining > warnMs + 5_000) {
            val label = Graph.apps.labelForPackage(pkg)
            val r = Runnable {
                if (currentPkg == pkg) {
                    val left = formatMinutes(Graph.settings.value.warnMinutes)
                    Toast.makeText(this, "$left left on $label today", Toast.LENGTH_LONG).show()
                }
            }
            warn = r
            main.postDelayed(r, remaining - warnMs)
        }
    }

    private fun askConsent(pkg: String, limit: AppLimit) {
        val gen = generation
        Graph.scope.launch(Dispatchers.IO) {
            val used = Graph.usage.usageTodayMs(pkg, maxAgeMs = 10_000)
            main.post {
                if (gen != generation || currentPkg != pkg || Graph.limits.sessionConsent == pkg) return@post
                val intent = BlockActivity.intent(this@FocusAccessibilityService, pkg, used, limit.minutes, midSession = true, consent = true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                try {
                    startActivity(intent)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun block(pkg: String, usedMs: Long, limit: AppLimit) {
        Log.i(TAG, "$pkg: wall")
        Graph.limits.recordBlocked(pkg)
        val intent = BlockActivity.intent(this, pkg, usedMs, limit.minutes, midSession = true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "FocusTimer"

        /** As [com.focus.launcher.data.ForegroundTracker]'s grace: time for a pause to reach the usage log. */
        private const val BESIDE_GRACE_MS = 3_000L

        @Volatile
        private var instance: FocusAccessibilityService? = null

        val isRunning: Boolean get() = instance != null

        /** Re-checks the app in front; call after limits or passes change. */
        fun recheck() {
            val service = instance ?: return
            service.main.post {
                service.evaluate()
                service.checkBeside()
            }
        }

        fun openNotifications(): Boolean =
            instance?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) ?: false

        fun lockScreen(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            return instance?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false
        }
    }
}
