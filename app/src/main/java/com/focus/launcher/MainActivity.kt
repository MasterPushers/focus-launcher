package com.focus.launcher

import com.focus.launcher.data.Tip
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focus.launcher.data.AppEntry
import com.focus.launcher.data.appListOrder
import com.focus.launcher.data.mergeSorted
import com.focus.launcher.data.Settings
import com.focus.launcher.data.folder
import com.focus.launcher.service.WeeklyReview
import com.focus.launcher.ui.drawer.AppMenu
import com.focus.launcher.ui.drawer.FolderMenu
import com.focus.launcher.ui.TestTags
import com.focus.launcher.ui.drawer.DrawerScreen
import com.focus.launcher.ui.home.HomeScreen
import com.focus.launcher.ui.home.homeDragging
import com.focus.launcher.ui.launchApp
import com.focus.launcher.ui.openWebSearch
import com.focus.launcher.ui.theme.FocusTheme
import com.focus.launcher.ui.theme.applyFocusWindow
import com.focus.launcher.ui.theme.darkNow
import com.focus.launcher.ui.theme.systemDark
import com.focus.launcher.data.darkFor
import com.focus.launcher.data.needsUsageAccess
import com.focus.launcher.util.Perms
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** The home screen (page 0) and, one swipe to the left, the app drawer (page 1). */
class MainActivity : ComponentActivity() {
    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Graph.settings.value.let { applyFocusWindow(it.darkFor(systemDark()), it.hideStatusBar) }
        // First start ever: the introduction, once. Marked as seen here already, so that pressing
        // Home in the middle of it never brings it back.
        if (savedInstanceState == null && !Graph.state.tutorialSeen) {
            Graph.state.tutorialSeen = true
            startActivity(SettingsActivity.intent(this, "welcome"))
        }
        setContent {
            val settings by Graph.settings.flow.collectAsStateWithLifecycle()
            // Following the system theme: the activity is not recreated when dark mode changes
            // (configChanges), so the window and its bars are redone here.
            val dark = settings.darkNow()
            LaunchedEffect(dark, settings.hideStatusBar) { applyFocusWindow(dark, settings.hideStatusBar) }
            FocusTheme(settings) { Launcher(settings, homePresses) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The Home button while the launcher is already showing: go back to page 0.
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) homePresses.tryEmit(Unit)
    }
}

private var lastBackfill = 0L

@Composable
private fun Launcher(settings: Settings, homePresses: Flow<Unit>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val apps by Graph.apps.apps.collectAsStateWithLifecycle()
    // Shortcuts pinned from other apps (issues 14, 37) are rows of the app list, in its order.
    val pinned by Graph.shortcuts.pinned.collectAsStateWithLifecycle()
    val listed = remember(apps, pinned) { mergeSorted(apps, pinned, appListOrder()) }
    val loaded by Graph.apps.loaded.collectAsStateWithLifecycle()
    val today by Graph.usage.today.collectAsStateWithLifecycle()
    val pendingReview by Graph.state.pendingReview.collectAsStateWithLifecycle()
    val tip by Graph.state.tip.collectAsStateWithLifecycle()

    val pager = rememberPagerState { 2 }
    // The drawer counts as open from the moment a swipe is let go towards it: not halfway through
    // the drag, where the finger can still turn back (the keyboard used to pop up and drop again),
    // and not only once the page has settled (the keyboard would come late). So the keyboard
    // rises while the page glides in, and falls while it glides out.
    val pagerDragged by pager.interactionSource.collectIsDraggedAsState()
    val drawerActive by remember { derivedStateOf { if (pagerDragged) pager.settledPage == 1 else pager.targetPage == 1 } }
    var query by remember { mutableStateOf("") }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    // Id of the folder whose long-press menu is open (issue 64).
    var menuFolder by remember { mutableStateOf<String?>(null) }
    // Set when that menu was opened from a corner shortcut: true = left, false = right.
    var menuCorner by remember { mutableStateOf<Boolean?>(null) }
    var wantsSearchFocus by remember { mutableStateOf(false) }
    var resumeCount by remember { mutableIntStateOf(0) }
    var usageAccess by remember { mutableStateOf(Perms.hasUsageAccess()) }
    var setupIncomplete by remember { mutableStateOf(false) }

    // Every return to the launcher: re-read permissions, refresh today's numbers (then keep them
    // ticking once a minute), and see whether a weekly review has come due.
    LifecycleResumeEffect(settings.timersEnabled, settings.showScreenTime, settings.weeklyEnabled) {
        resumeCount++
        Graph.shortcuts.recheck()
        usageAccess = Perms.hasUsageAccess()
        // Usage access only counts while something switched on uses it (issue 69).
        setupIncomplete = !Perms.isDefaultLauncher(context) || (!usageAccess && settings.needsUsageAccess()) ||
            (settings.timersEnabled && !Perms.isTimerServiceEnabled(context))
        val job = scope.launch {
            WeeklyReview.checkDue()
            val now = System.currentTimeMillis()
            if (usageAccess && now - lastBackfill > 6 * 3_600_000L) {
                lastBackfill = now
                launch { Graph.usage.backfill() }
            }
            while (true) {
                Graph.usage.refreshToday()
                delay(60_000)
            }
        }
        onPauseOrDispose { job.cancel() }
    }

    // Leaving the launcher (an app was opened, the screen went off) always resets it to page 0.
    LifecycleStartEffect(Unit) {
        onStopOrDispose {
            query = ""
            menuApp = null
            menuFolder = null
            wantsSearchFocus = false
            scope.launch { pager.scrollToPage(0) }
        }
    }

    // Arrived in the app list, by whichever way: that tip is learnt.
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage == 1) {
            Graph.state.did(Tip.SWIPE_LEFT)
            Graph.state.foundApps()
        }
    }

    LaunchedEffect(Unit) {
        homePresses.collect {
            menuApp = null
            menuFolder = null
            query = ""
            if (pager.currentPage != 0) pager.animateScrollToPage(0)
        }
    }

    // A launcher is never "backed out of": back only returns from the drawer to home.
    BackHandler {
        if (pager.currentPage != 0) scope.launch { pager.animateScrollToPage(0) }
    }

    val launch: (AppEntry) -> Unit = { entry -> launchApp(context, scope, entry) }
    // The app swipe right opens, if the user chose one; null means the web search.
    val swipeRightEntry = remember(apps, settings.swipeRightApp) { apps.firstOrNull { it.key == settings.swipeRightApp } }

    HorizontalPager(
        state = pager,
        // There is no page to the left of home, so the pager ignores that swipe. Watch it on the
        // way down (Initial pass, nothing consumed) and open the web search instead, the way the
        // page left of a stock home screen does.
        modifier = Modifier.fillMaxSize().pointerInput(settings.swipeRightSearch, swipeRightEntry) {
            if (!settings.swipeRightSearch) return@pointerInput
            val threshold = 72.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (pager.currentPage != 0 || pager.isScrollInProgress) return@awaitEachGesture
                if (homeDragging.value) return@awaitEachGesture
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if (homeDragging.value) break // a fast app is being dragged: no web search from a sideways wobble
                    val moved = change.position - down.position
                    if (moved.x > threshold && moved.x > abs(moved.y) * 2) {
                        val entry = swipeRightEntry
                        if (entry != null) launch(entry) else openWebSearch(context)
                        Graph.state.did(Tip.SWIPE_RIGHT)
                        break
                    }
                }
            }
        },
        beyondViewportPageCount = 1,
        userScrollEnabled = !homeDragging.value,
        key = { it },
    ) { page ->
        // The page being left fades and sinks back a touch while the other one arrives. Done in
        // graphicsLayer, which runs in the draw phase: the swipe never triggers a recomposition.
        Box(
            Modifier.fillMaxSize().testTag(if (page == 0) TestTags.HOME_PAGE else TestTags.APP_LIST).graphicsLayer {
                val distance = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                // Text on a flat background never overlaps itself, so each draw call can simply be
                // made more transparent. The default would render the whole page into a full-screen
                // off-screen buffer on every frame of the swipe: more memory and GPU for no gain.
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = (1f - distance * 1.2f).coerceIn(0f, 1f)
                val scale = 1f - 0.05f * distance
                scaleX = scale
                scaleY = scale
            },
        ) {
            if (page == 0) {
                HomeScreen(
                    settings = settings,
                    apps = apps,
                    today = today,
                    usageAccess = usageAccess,
                    setupIncomplete = setupIncomplete,
                    pendingReview = pendingReview.takeIf { settings.weeklyEnabled }, // switched off: no "ready" line either
                    resumeCount = resumeCount,
                    onLaunch = launch,
                    onAppMenu = { Graph.state.did(Tip.APP_MENU); menuCorner = null; menuApp = it },
                    onCornerMenu = { app, left -> menuCorner = left; menuApp = app },
                    onFolderMenu = { menuFolder = it.id },
                    onOpenDrawer = { focusSearch ->
                        wantsSearchFocus = focusSearch
                        scope.launch { pager.animateScrollToPage(1) }
                    },
                    onOpenSettings = { route -> context.startActivity(SettingsActivity.intent(context, route)) },
                    onOpenReview = { week -> context.startActivity(ReviewActivity.intent(context, week)) },
                )
            } else {
                DrawerScreen(
                    settings = settings,
                    apps = listed,
                    loaded = loaded,
                    today = today,
                    query = query,
                    onQueryChange = { query = it },
                    isActive = drawerActive,
                    wantsSearchFocus = wantsSearchFocus,
                    onSearchFocusHandled = { wantsSearchFocus = false },
                    onLaunch = launch,
                    onAppMenu = { Graph.state.did(Tip.APP_MENU); menuCorner = null; menuApp = it },
                    onFolderMenu = { menuFolder = it.id },
                    hint = tip?.takeIf { it == Tip.APP_MENU }?.let { it.gesture + "  →  " + it.result },
                    // Swipe down at the top of the list (issue 38): what Back does.
                    onClose = { scope.launch { pager.animateScrollToPage(0) } },
                )
            }
        }
    }

    menuApp?.let { app ->
        AppMenu(
            app = app,
            settings = settings,
            today = today,
            onDismiss = { menuApp = null },
            onOpenSetup = { context.startActivity(SettingsActivity.intent(context, "setup")) },
            onLaunch = launch,
            corner = menuCorner,
        )
    }
    menuFolder?.let { id ->
        settings.folder(id)?.let { folder -> key(id) { FolderMenu(folder, settings, apps, onDismiss = { menuFolder = null }) } }
    }
}
