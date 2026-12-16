package com.focus.launcher.ui.settings

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focus.launcher.BlockActivity
import com.focus.launcher.Graph
import com.focus.launcher.ReviewActivity
import com.focus.launcher.VisitActivity
import com.focus.launcher.data.AppCategory
import com.focus.launcher.data.AppEntry
import com.focus.launcher.data.LimitSource
import com.focus.launcher.data.Settings
import com.focus.launcher.data.TimeFormat
import com.focus.launcher.data.WeekSummary
import com.focus.launcher.service.FocusAccessibilityService
import com.focus.launcher.service.WeeklyReview
import com.focus.launcher.ui.components.AppPickerDialog
import com.focus.launcher.ui.components.ChoiceDialog
import com.focus.launcher.ui.components.MultiChoiceDialog
import com.focus.launcher.ui.components.SettingRow
import com.focus.launcher.ui.components.ToggleRow
import com.focus.launcher.ui.block.VisitCard
import com.focus.launcher.ui.drawer.TimerDialog
import com.focus.launcher.ui.home.currentLocale
import com.focus.launcher.util.formatHour
import com.focus.launcher.util.formatMinutes
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

/** Timer settings change what the service should be doing right now, so poke it after each edit. */
private fun updateTimers(transform: (Settings) -> Settings) {
    Graph.settings.update(transform)
    FocusAccessibilityService.recheck()
}

private fun dailyLabel(minutes: Int) = if (minutes > 0) "${formatMinutes(minutes)} a day" else "Off"

private fun afterVisitLabel(lockMinutes: Int) = if (lockMinutes > 0) "Lock for ${formatMinutes(lockMinutes)}" else "Ask to continue"

// ---- App timers ------------------------------------------------------------------------------

private enum class TimerDialogKind { NONE, SOCIAL, GAMES, VIDEO, CONTINUE, PAUSE, WARN, VISIT_PAUSE, VISIT_LENGTHS, AFTER_VISIT }

private val DEFAULT_CHOICES = listOf(0, 10, 15, 20, 30, 45, 60, 90, 120)

@Composable
internal fun TimersPage(settings: Settings, apps: List<AppEntry>, status: SetupStatus, onBack: () -> Unit, go: (String) -> Unit) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf(TimerDialogKind.NONE) }
    val close = { dialog = TimerDialogKind.NONE }
    val on = settings.timersEnabled
    val limited = remember(apps, settings) { apps.map { it.packageName }.distinct().count { Graph.limits.limitFor(it, settings) != null } }

    Page("App timers", onBack) {
        ToggleRow(
            "App timers", on,
            subtitle = "Give distracting apps a daily allowance. When it is used up, Focus locks the app for the rest of the day.",
        ) { v -> updateTimers { it.copy(timersEnabled = v) } }

        if (on && !(status.usageAccess && status.timerService)) {
            Note(
                when {
                    !status.usageAccess -> "Timers cannot count anything until usage access is allowed.  Open setup  →"
                    else -> "The Focus timer service is off: apps are only locked when opened from Focus, not while you are inside them.  Open setup  →"
                },
            ) { go(Routes.SETUP) }
        }

        Section("Automatic limits")
        SettingRow("Social media", subtitle = "Feeds, social networks and dating apps. Not mail, browsers or messengers.", value = dailyLabel(settings.socialDefaultMin), enabled = on, onClick = { dialog = TimerDialogKind.SOCIAL })
        SettingRow("Games", subtitle = "Every app the Play Store lists as a game.", value = dailyLabel(settings.gameDefaultMin), enabled = on, onClick = { dialog = TimerDialogKind.GAMES })
        SettingRow("Video & streaming", subtitle = "YouTube, Netflix and other video apps.", value = dailyLabel(settings.videoDefaultMin), enabled = on, onClick = { dialog = TimerDialogKind.VIDEO })
        SettingRow("Limited apps", subtitle = "See exactly which apps these cover, change one, or add your own.", value = limited.toString(), enabled = on, onClick = { go(Routes.TIMER_APPS) })
        Note("An automatic limit only applies to apps without a limit of their own. Browsers, mail, messengers and other tools are never limited unless you add a timer yourself.")

        Section("When time is up")
        ToggleRow("Allow “continue for a few minutes”", settings.allowContinue, enabled = on) { v -> updateTimers { it.copy(allowContinue = v) } }
        SettingRow(
            "Continue options",
            value = settings.continueOptions.sorted().joinToString(", ") + " min",
            enabled = on && settings.allowContinue,
            onClick = { dialog = TimerDialogKind.CONTINUE },
        )
        ToggleRow(
            "Allow “ignore the limit for today”", settings.allowBypass, enabled = on,
            subtitle = if (!settings.allowContinue && !settings.allowBypass) "Strict mode: with both off, a locked app stays locked until midnight." else null,
        ) { v -> updateTimers { it.copy(allowBypass = v) } }
        ToggleRow(
            "Ask before every open after ignoring", settings.askAfterBypass, enabled = on && settings.allowBypass,
            subtitle = "Ignoring a limit does not make the app free for the day: Focus still asks “open anyway?” each time.",
        ) { v -> updateTimers { it.copy(askAfterBypass = v) } }
        SettingRow(
            "Pause before continuing",
            subtitle = "A short wait before the continue choices unlock. Time to change your mind.",
            value = if (settings.frictionSeconds > 0) "${settings.frictionSeconds} s" else "None",
            enabled = on, onClick = { dialog = TimerDialogKind.PAUSE },
        )
        SettingRow(
            "Heads-up before the limit",
            value = if (settings.warnMinutes > 0) formatMinutes(settings.warnMinutes) else "Off",
            enabled = on, onClick = { dialog = TimerDialogKind.WARN },
        )

        // Issues 65-67: a pause before each visit, a length chosen for it, and what its end does.
        Section("Each visit")
        val pause = settings.pauseBeforeOpening
        ToggleRow(
            "Pause before opening", pause, enabled = on,
            subtitle = "An app with a timer first asks “are you sure?”, waits a few seconds, then asks how long you want to stay.",
        ) { v -> updateTimers { it.copy(pauseBeforeOpening = v) } }
        SettingRow(
            "Length of the pause",
            subtitle = "A thin line fills up; the choices unlock when it is full. Its own setting: the pause on the lock screen stays as it is.",
            value = "${settings.pauseSeconds} s",
            enabled = on && pause, onClick = { dialog = TimerDialogKind.VISIT_PAUSE },
        )
        SettingRow(
            "Visit lengths",
            value = settings.visitOptions.sorted().joinToString(", ") + " min",
            enabled = on && pause, onClick = { dialog = TimerDialogKind.VISIT_LENGTHS },
        )
        SettingRow(
            "When a visit is over",
            subtitle = "Ask “are you sure you want to continue?” over the app, with the same pause, or go home and lock the app for a while. Needs the Focus timer service.",
            value = afterVisitLabel(settings.lockAfterVisitMin),
            enabled = on && pause, onClick = { dialog = TimerDialogKind.AFTER_VISIT },
        )
        SettingRow("Preview the pause", onClick = {
            context.startActivity(VisitActivity.intent(context, VisitCard.PAUSE, context.packageName, overApp = false, preview = true))
        })

        Section("")
        SettingRow("Preview the lock screen", onClick = {
            context.startActivity(
                BlockActivity.intent(context, context.packageName, usedMs = 31 * 60_000L, limitMinutes = 30, midSession = false, preview = true),
            )
        })
    }

    when (dialog) {
        TimerDialogKind.NONE -> Unit
        TimerDialogKind.SOCIAL -> ChoiceDialog(
            "Social media", DEFAULT_CHOICES.map { it to dailyLabel(it) }, settings.socialDefaultMin, close,
            subtitle = "Instagram, X, Reddit, Snapchat, LinkedIn, dating apps and the like.",
        ) { v -> updateTimers { it.copy(socialDefaultMin = v) } }
        TimerDialogKind.VIDEO -> ChoiceDialog(
            "Video & streaming", DEFAULT_CHOICES.map { it to dailyLabel(it) }, settings.videoDefaultMin, close,
            subtitle = "YouTube, Netflix, Prime Video and anything else Android lists as a video app.",
        ) { v -> updateTimers { it.copy(videoDefaultMin = v) } }
        TimerDialogKind.GAMES -> ChoiceDialog(
            "Games", DEFAULT_CHOICES.map { it to dailyLabel(it) }, settings.gameDefaultMin, close,
            subtitle = "Every app Android lists as a game.",
        ) { v -> updateTimers { it.copy(gameDefaultMin = v) } }
        TimerDialogKind.CONTINUE -> MultiChoiceDialog(
            "Continue options", listOf(1, 2, 5, 10, 15, 20, 30).map { it to "$it min" }, settings.continueOptions.toSet(), close,
            subtitle = "Up to four are shown on the lock screen.",
        ) { picked -> updateTimers { it.copy(continueOptions = picked.sorted().take(4).ifEmpty { listOf(5) }) } }
        TimerDialogKind.PAUSE -> ChoiceDialog(
            "Pause before continuing", listOf(0, 3, 5, 10, 20, 30, 60).map { it to if (it == 0) "None" else "$it seconds" },
            settings.frictionSeconds, close,
        ) { v -> updateTimers { it.copy(frictionSeconds = v) } }
        TimerDialogKind.VISIT_PAUSE -> ChoiceDialog(
            "Length of the pause", listOf(3, 5, 10, 15, 20, 30, 60).map { it to "$it seconds" },
            settings.pauseSeconds, close,
        ) { v -> updateTimers { it.copy(pauseSeconds = v) } }
        TimerDialogKind.VISIT_LENGTHS -> MultiChoiceDialog(
            "Visit lengths", listOf(1, 2, 5, 10, 15, 20, 30, 45, 60).map { it to "$it min" }, settings.visitOptions.toSet(), close,
            subtitle = "Up to four are offered when an app opens, and again when a visit is over.",
        ) { picked -> updateTimers { it.copy(visitOptions = picked.sorted().take(4).ifEmpty { listOf(15) }) } }
        TimerDialogKind.AFTER_VISIT -> ChoiceDialog(
            "When a visit is over", listOf(0, 5, 10, 15, 30, 60).map { it to afterVisitLabel(it) },
            settings.lockAfterVisitMin, close,
            subtitle = "Locked, the app cannot be opened until the time is up.",
        ) { v -> updateTimers { it.copy(lockAfterVisitMin = v) } }
        TimerDialogKind.WARN -> ChoiceDialog(
            "Heads-up before the limit", listOf(0, 1, 2, 5, 10).map { it to if (it == 0) "Off" else "${formatMinutes(it)} before" },
            settings.warnMinutes, close,
        ) { v -> updateTimers { it.copy(warnMinutes = v) } }
    }
}

@Composable
internal fun TimerAppsPage(settings: Settings, apps: List<AppEntry>, onBack: () -> Unit, go: (String) -> Unit) {
    val today by Graph.usage.today.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<AppEntry?>(null) }
    var adding by remember { mutableStateOf(false) }

    // One row per package, even when an app has several launcher entries or a work-profile twin.
    val packages = remember(apps) { apps.distinctBy { it.packageName } }
    val limited = remember(packages, settings) {
        packages.mapNotNull { app -> Graph.limits.limitFor(app.packageName, settings)?.let { app to it } }
    }
    val exempt = remember(packages, settings) {
        packages.filter { settings.appLimits[it.packageName] == 0 && Graph.limits.categoryDefaultFor(it.packageName, settings) != null }
    }
    // Android calls these "social", but that label also covers tools. Focus will not guess.
    val unsure = remember(packages, settings) {
        packages.filter { it.category == AppCategory.UNSURE && it.packageName !in settings.appLimits && Graph.apps.canLimit(it.packageName) }
    }

    Page("Limited apps", onBack) {
        SettingRow("Add a timer", subtitle = "Any app can have one, not just social apps and games.", onClick = { adding = true })

        if (limited.isNotEmpty()) Section("With a daily limit")
        for ((app, limit) in limited) {
            SettingRow(
                app.label,
                subtitle = when (limit.source) {
                    LimitSource.APP -> "Own limit"
                    LimitSource.SOCIAL_DEFAULT -> "Social media, automatic"
                    LimitSource.GAME_DEFAULT -> "Game, automatic"
                    LimitSource.VIDEO_DEFAULT -> "Video, automatic"
                },
                value = formatMinutes(limit.minutes),
                onClick = { editing = app },
            )
        }
        if (limited.isEmpty()) {
            Note("No app is limited right now. Add a timer above, or set automatic limits for social apps and games on the previous page.")
        }

        if (exempt.isNotEmpty()) {
            Section("Excluded from the automatic limits")
            for (app in exempt) SettingRow(app.label, value = "No limit", onClick = { editing = app })
        }

        if (unsure.isNotEmpty()) {
            Section("Not sure about these")
            Note("Android files these under “social”, a label it also gives to mail, browsers and messengers. Focus leaves them alone; tap one to give it a timer.")
            for (app in unsure) SettingRow(app.label, value = "Add", onClick = { editing = app })
        }
    }

    editing?.let { app ->
        TimerDialog(
            packageName = app.packageName,
            label = app.label,
            settings = settings,
            usedToday = today?.perApp?.get(app.packageName),
            onDismiss = { editing = null },
            onOpenSetup = { go(Routes.SETUP) },
        )
    }
    if (adding) {
        AppPickerDialog(
            title = "Add a timer",
            apps = packages.filter { Graph.apps.canLimit(it.packageName) },
            onDismiss = { adding = false },
            onPick = { editing = it },
        )
    }
}

// ---- Weekly review ---------------------------------------------------------------------------

private enum class WeeklyDialog { NONE, WEEK_START, HOUR }

@Composable
internal fun WeeklyPage(settings: Settings, status: SetupStatus, onBack: () -> Unit, go: (String) -> Unit) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf(WeeklyDialog.NONE) }
    val close = { dialog = WeeklyDialog.NONE }
    val on = settings.weeklyEnabled
    val use24h = when (settings.timeFormat) {
        TimeFormat.SYSTEM -> DateFormat.is24HourFormat(context)
        TimeFormat.H24 -> true
        TimeFormat.H12 -> false
    }
    val lastDay = (if (settings.weekStartsMonday) DayOfWeek.SUNDAY else DayOfWeek.SATURDAY)
        .getDisplayName(TextStyle.FULL, currentLocale())

    fun change(transform: (Settings) -> Settings) {
        Graph.settings.update(transform)
        WeeklyReview.schedule(context)
    }

    Page("Weekly review", onBack) {
        ToggleRow(
            "Weekly review", on,
            subtitle = "At the end of each week Focus adds it all up: total time, which apps, which hours of the day, " +
                "how often you went past a limit. Then it asks what you want to change.",
        ) { v -> change { it.copy(weeklyEnabled = v) } }

        Section("Schedule")
        SettingRow("Week starts on", value = if (settings.weekStartsMonday) "Monday" else "Sunday", onClick = { dialog = WeeklyDialog.WEEK_START })
        SettingRow("Review is ready", subtitle = "A line on the home screen, plus a notification if allowed.", value = "$lastDay, ${formatHour(settings.reviewHour, use24h)}", enabled = on, onClick = { dialog = WeeklyDialog.HOUR })
        if (on && !status.notifications) {
            Note("Notifications are off, so the reminder will only show on the home screen.  Open setup  →") { go(Routes.SETUP) }
        }

        Section("Screen time")
        SettingRow(
            "Not counted",
            subtitle = "Apps left out of screen time: on the home screen, in today's view and in the review. A map or an alarm clock, say. Their timers still work.",
            value = settings.notCounted.size.toString(),
            onClick = { go(Routes.NOT_COUNTED) },
        )

        Section("")
        SettingRow("Open this week so far", onClick = {
            context.startActivity(ReviewActivity.intent(context, WeekSummary.weekStartOf(LocalDate.now(), settings.weekStartsMonday)))
        })
    }

    when (dialog) {
        WeeklyDialog.NONE -> Unit
        WeeklyDialog.WEEK_START -> ChoiceDialog("Week starts on", listOf(true to "Monday", false to "Sunday"), settings.weekStartsMonday, close) { v ->
            change { it.copy(weekStartsMonday = v) }
        }
        WeeklyDialog.HOUR -> ChoiceDialog(
            "Review is ready at", (6..23).map { it to formatHour(it, use24h) }, settings.reviewHour, close,
            subtitle = "On $lastDay, the last day of your week.",
        ) { v -> change { it.copy(reviewHour = v) } }
    }
}

// ---- Not counted in screen time (issue 31, issue 50) -----------------------------------------

@Composable
internal fun NotCountedPage(settings: Settings, apps: List<AppEntry>, onBack: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    // Screen time is kept per package, so one row per package however many launcher entries it has.
    val packages = remember(apps) { apps.distinctBy { it.packageName } }
    val left = remember(packages, settings.notCounted) { packages.filter { it.packageName in settings.notCounted }.sortedBy { it.label.lowercase() } }
    // An app that was uninstalled meanwhile can still be in the list; it is named by its package.
    val gone = settings.notCounted - packages.mapTo(HashSet()) { it.packageName }

    Page("Not counted", onBack) {
        Note("These apps are left out of screen time: the total on the home screen, today's view and the weekly review. Their timers still work. Tap one to count it again.")
        SettingRow("Add an app", onClick = { adding = true })
        if (left.isNotEmpty() || gone.isNotEmpty()) Section("Left out")
        for (app in left) {
            SettingRow(app.label, value = "Count again", onClick = { Graph.settings.update { it.copy(notCounted = it.notCounted - app.packageName) } })
        }
        for (pkg in gone) {
            SettingRow(Graph.apps.labelForPackage(pkg), value = "Count again", onClick = { Graph.settings.update { it.copy(notCounted = it.notCounted - pkg) } })
        }
    }

    if (adding) {
        AppPickerDialog(
            title = "Leave out of screen time",
            apps = packages.filter { it.packageName !in settings.notCounted && it.packageName != Graph.app.packageName },
            onDismiss = { adding = false },
            onPick = { app -> Graph.settings.update { it.copy(notCounted = it.notCounted + app.packageName) } },
        )
    }
}
