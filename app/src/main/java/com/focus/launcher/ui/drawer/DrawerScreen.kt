package com.focus.launcher.ui.drawer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focus.launcher.Graph
import com.focus.launcher.data.AppEntry
import com.focus.launcher.data.AppFolder
import com.focus.launcher.data.DayUsage
import com.focus.launcher.data.DrawerSort
import com.focus.launcher.data.Settings
import com.focus.launcher.data.groupIntoFolders
import com.focus.launcher.data.sortedByName
import com.focus.launcher.ui.TestTags
import com.focus.launcher.ui.components.ChoiceDialog
import com.focus.launcher.ui.components.Hairline
import com.focus.launcher.ui.components.Label
import com.focus.launcher.ui.components.T
import com.focus.launcher.ui.components.VSpace
import com.focus.launcher.ui.components.WorkBadge
import com.focus.launcher.ui.components.focusTextStyle
import com.focus.launcher.ui.components.hasColourGlyphs
import com.focus.launcher.ui.components.monochrome
import com.focus.launcher.ui.components.press
import com.focus.launcher.ui.searchWebFor
import com.focus.launcher.ui.theme.LocalFocusColors
import com.focus.launcher.util.formatDuration
import com.focus.launcher.util.formatMinutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer
import kotlin.math.abs

private const val DAY_MS = 86_400_000L

/**
 * Page two of the launcher: a search bar, the apps installed in the last 24 hours, and every app
 * as a plain list. With a work profile the list splits into Personal / Work tabs; "Sort" orders it
 * A–Z, by most used or by last used. Search always covers both profiles. No icons anywhere.
 * Android 15's private space gets a Private tab (issue 15, `ProfileTabs.kt`); its apps are listed
 * there and nowhere else, not in the search either.
 * Folders (issue 64) sit above the apps, by name, closed until tapped; an app in a folder is shown
 * inside it, not a second time in the list. Long-press a row, folder or app, for its menu.
 */
@Composable
fun DrawerScreen(
    settings: Settings,
    apps: List<AppEntry>,
    loaded: Boolean,
    today: DayUsage?,
    query: String,
    onQueryChange: (String) -> Unit,
    isActive: Boolean,
    wantsSearchFocus: Boolean,
    onSearchFocusHandled: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onAppMenu: (AppEntry) -> Unit,
    onFolderMenu: (AppFolder) -> Unit,
    /** A tip that is about this page, shown under the search bar until it has been done. */
    hint: String? = null,
    /** Back to the home screen: a swipe down at the top of the list ([Settings.swipeDownCloses]). */
    onClose: () -> Unit = {},
) {
    val c = LocalFocusColors.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val visible = remember(apps, settings.hidden) { apps.filter { it.key !in settings.hidden } }
    // Stripping accents is the expensive part of search; do it once per list, not per keystroke.
    val searchNames = remember(visible) { visible.associate { it.key to normalize(it.label) } }
    // The letters each name can be typed by ("fe" for FairEmail), also once per list.
    val searchCapitals = remember(visible) { visible.associate { it.key to capitals(it.label) } }
    val searching = query.isNotBlank()

    val hasWork = remember(visible) { visible.any { it.isWorkProfile } }
    // Android 15's private space: null without one. Its apps never come in through `apps`, and
    // carry no install time, so "Installed in the last 24 hours" never lists them.
    val space by Graph.apps.privateSpace.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(DrawerTab.PERSONAL) }
    // Found through the search while Android hides the locked space: its tab stays for this visit.
    var askedPrivate by remember { mutableStateOf(false) }
    val tabs = drawerTabs(hasWork, showsPrivateTab(space != null, space?.locked == true, space?.hiddenWhileLocked == true, askedPrivate))
    // The tab choice only counts while that tab is there.
    val shown = shownTab(tab, tabs)
    val workTab = shown == DrawerTab.WORK
    val privateTab = shown == DrawerTab.PRIVATE
    // Search alone (issue 60): with the list switched off, nothing but the search bar until something is typed.
    // Not on the Private tab: the space is opened on purpose (by its search row), and its apps are never searchable.
    val listHidden = !searching && !settings.showAppsBeforeTyping && !privateTab
    val inProfile = remember(visible, hasWork, workTab, privateTab, space) {
        when {
            privateTab -> space?.apps.orEmpty()
            hasWork -> visible.filter { it.isWorkProfile == workTab }
            else -> visible
        }
    }
    // The private space's own rows: "locked" on its tab, or the space itself as a search result.
    val privateLocked = privateTab && !searching && space?.locked == true
    val privateFound = searching && space != null && looksForPrivateSpace(query)
    // Opening the drawer checks the private space is as shown. Leaving it hides a space that was
    // only found through the search; the tab choice stays, as Work's does (Android's PIN screen
    // can take the launcher off the screen, and after it the Private tab should be waiting).
    LaunchedEffect(isActive) {
        if (isActive) {
            withContext(Dispatchers.IO) { Graph.apps.checkPrivateSpace() }
        } else {
            askedPrivate = false
        }
    }

    val sort = settings.drawerSort
    var sortDialog by remember { mutableStateOf(false) }
    // package -> (foreground ms over the last week, last time used). Only read when a sort needs it.
    var stats by remember { mutableStateOf<Map<String, Pair<Long, Long>>>(emptyMap()) }
    // Scrolling through the list is browsing, not typing: give the keyboard's half of the screen back.
    val listDragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(listDragged) {
        if (listDragged) {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }
    // Search results ignore the sort, so without the list there is nothing to read this for.
    LaunchedEffect(sort, isActive, settings.showAppsBeforeTyping) {
        if (isActive && settings.showAppsBeforeTyping && sort != DrawerSort.ALPHA) stats = withContext(Dispatchers.IO) { Graph.usage.sortStats() }
    }
    // The gesture outlives recompositions: it reads these as they are now.
    val active by rememberUpdatedState(isActive)
    val close by rememberUpdatedState(onClose)
    // Usage inside a work profile is invisible to us, so those apps count as 0 and stay
    // alphabetical. sortedByDescending is stable: ties keep their A–Z order.
    val sorted = remember(inProfile, sort, stats) {
        when (sort) {
            DrawerSort.ALPHA -> inProfile
            DrawerSort.MOST_USED -> inProfile.sortedByDescending { if (!it.isPersonal) 0L else stats[it.packageName]?.first ?: 0L }
            DrawerSort.RECENT -> inProfile.sortedByDescending { if (!it.isPersonal) 0L else stats[it.packageName]?.second ?: 0L }
        }
    }
    // Folders, by name. Each shows the apps of this tab that are in it, in the list's order; one
    // with none of them here is not shown. The apps in a folder leave the list below.
    val folders = remember(settings.folders) { settings.folders.sortedByName() }
    val grouping = remember(sorted, folders) { groupIntoFolders(sorted, folders) { it.key } }
    // Ids of the folders that are open. All close again whenever the drawer is left.
    var open by remember { mutableStateOf(emptySet<String>()) }
    val toggle: (String) -> Unit = { id -> open = if (id in open) open - id else open + id }
    // Search ignores tab and sort: it looks through both profiles and ranks by match. Apps in
    // folders match like any other app; a folder whose name matches is listed after them.
    val ranked = remember(visible, query, searchNames, searchCapitals) {
        if (query.isBlank()) emptyList() else rankApps(visible, query, searchNames, searchCapitals)
    }
    val results = remember(ranked, grouping, query, listHidden) {
        if (searching) ranked.map { it.second } else if (listHidden) emptyList() else grouping.loose
    }
    val rankedFolders = remember(visible, folders, query) {
        if (query.isBlank() || folders.isEmpty()) emptyList()
        else rankMatches(groupIntoFolders(visible, folders) { it.key }.folders, normalize(query), { capitals(it.first.name) }) { normalize(it.first.name) }
    }
    // A sum typed into the search (issue 60): its answer is the first row, and a tap copies it.
    val calculation = remember(query) { if (searching) calculate(query) else null }
    val shownFolders = if (searching) rankedFolders.map { it.second } else if (listHidden) emptyList() else grouping.folders
    val recent = remember(inProfile, settings.showRecentInstalls, listHidden) {
        if (!settings.showRecentInstalls || listHidden) emptyList()
        else {
            val cutoff = System.currentTimeMillis() - DAY_MS
            inProfile.filter { it.firstInstallTime >= cutoff && it.packageName != Graph.app.packageName }
                .sortedByDescending { it.firstInstallTime }
        }
    }
    // Number of list items that come before the alphabetical block (section labels + recent apps,
    // then each folder: its row, and while open its apps and the line under them).
    val leadingItems = if (searching) 0 else {
        (if (recent.isNotEmpty()) recent.size + 2 else 0) +
            grouping.folders.sumOf { (folder, inside) -> 1 + if (folder.id in open) inside.size + 1 else 0 }
    }
    // Letters only mean something in an alphabetical list.
    val letters = remember(results, sort, leadingItems, searching) {
        if (sort == DrawerSort.ALPHA && !searching) letterIndex(results, leadingItems) else emptyList()
    }

    // The keyboard only ever opens on purpose: by the "open right away" setting, by swiping up on
    // the home screen, or by tapping the search bar. In every other case make sure it is closed.
    LaunchedEffect(isActive) {
        if (isActive && (settings.autoKeyboard || wantsSearchFocus)) {
            searchFocus.requestFocus()
            keyboard?.show()
            onSearchFocusHandled()
        } else {
            focusManager.clearFocus()
            keyboard?.hide()
            // Folders start closed on every visit.
            open = emptySet()
            // Back to the top while nobody is looking, so the next visit starts at A, not where the last one ended.
            listState.scrollToItem(0)
        }
    }
    // stats is a key too: when it arrives the list reorders, and a keyed list would follow the old top row.
    LaunchedEffect(query, shown, sort, stats) { listState.scrollToItem(0) }
    // A new folder's row goes in above the row at the top, and the list would keep that row at the
    // top, leaving the new folder just out of sight. At the top of the list, show it.
    val folderCount = grouping.folders.size
    LaunchedEffect(folderCount) {
        if (listState.firstVisibleItemIndex <= folderCount && listState.firstVisibleItemScrollOffset == 0) listState.scrollToItem(0)
    }
    // Optional: open the app as soon as the search narrows down to exactly one (by name; see soleMatch).
    // A folder whose name holds the words may be what is wanted: then nothing opens by itself.
    // Nor does anything open while the search is a sum: its answer is what was asked for.
    LaunchedEffect(ranked, rankedFolders, query) {
        if (settings.autoLaunch && isActive && calculation == null && query.trim().length >= 2 && rankedFolders.none { it.first <= RANK_INSIDE }) {
            soleMatch(ranked)?.let(onLaunch)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        // Search bar
        Row(
            Modifier
                .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 10.dp)
                .fillMaxWidth()
                .border(1.dp, c.faint)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .testTag(TestTags.APP_SEARCH)
                    .focusRequester(searchFocus)
                    // This page is composed even while the home page is showing. Without this the
                    // off-screen field takes the window's initial focus and pops the keyboard.
                    .focusProperties { canFocus = isActive }
                    .padding(vertical = 14.dp),
                singleLine = true,
                textStyle = focusTextStyle(size = 18.sp),
                cursorBrush = SolidColor(c.fg),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go,
                ),
                // Go opens the best match; with only a folder matching it opens that; with nothing
                // matching, it searches the web for the words. A sum's answer comes first: Go copies it.
                keyboardActions = KeyboardActions(onAny = {
                    if (searching) {
                        val app = results.firstOrNull()
                        val folder = shownFolders.firstOrNull()?.first
                        when {
                            calculation != null -> copyAnswer(context, calculation)
                            app != null -> onLaunch(app)
                            folder != null -> {
                                open = open + folder.id
                                focusManager.clearFocus()
                                keyboard?.hide()
                            }
                            else -> searchWebFor(context, query)
                        }
                    }
                }),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) T("Search", size = 18.sp, color = c.faint, maxLines = 1)
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                T("Clear", Modifier.clickable { onQueryChange("") }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), size = 14.sp, color = c.dim)
            }
        }

        // Tabs and sort. Chips and the sort text carry their own padding, so both edges land on 30dp.
        if (!searching && !listHidden) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileTabs(tabs, shown) { tab = it }
                Spacer(Modifier.weight(1f))
                // On the Private tab "Lock" takes the place of "Sort": private apps have no usage to sort by.
                if (privateTab) {
                    if (space?.locked == false) PrivateLockButton { lockPrivateSpace(context, true) }
                } else {
                    T(
                        "Sort: ${sort.label}",
                        Modifier.press { sortDialog = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                        size = 13.sp, color = c.dim, maxLines = 1,
                    )
                }
            }
        }

        // Framed like the tips on the home page, so it reads as a tip and not as part of the list.
        if (hint != null && !searching && !listHidden) {
            T(hint, Modifier.padding(horizontal = 24.dp, vertical = 6.dp).border(1.dp, c.fg, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 9.dp), size = 15.sp, lineHeight = 21.sp)
        }

        var scrubbing by remember { mutableStateOf<Char?>(null) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val showIndex = !searching && sort == DrawerSort.ALPHA && letters.size > 5 && maxHeight > (letters.size * 15).dp

            LazyColumn(
                Modifier.fillMaxSize().swipeDownToClose(listState, settings.swipeDownCloses, { active }) {
                    focusManager.clearFocus()
                    keyboard?.hide()
                    close()
                },
                state = listState,
            ) {
                if (calculation != null) {
                    item(key = "calc") { CalculationRow(calculation) { copyAnswer(context, calculation) } }
                }
                if (!searching && recent.isNotEmpty()) {
                    item(key = "label:recent") { SectionLabel("Installed in the last 24 hours") }
                    items(recent, key = { "recent:" + it.key }) { app ->
                        AppRow(app, settings, today, showIndex, onLaunch, onAppMenu)
                    }
                    item(key = "label:all") { SectionLabel("All apps", top = 22) }
                }
                if (!searching) folderItems(shownFolders, open, settings, today, showIndex, toggle, onLaunch, onAppMenu, onFolderMenu)
                items(results, key = { it.key }) { app ->
                    AppRow(app, settings, today, showIndex, onLaunch, onAppMenu)
                }
                if (searching) folderItems(shownFolders, open, settings, today, showIndex, toggle, onLaunch, onAppMenu, onFolderMenu)
                if (privateLocked) privateLockedItem { lockPrivateSpace(context, false) }
                if (privateFound) {
                    privateSearchItem(space?.locked == true) {
                        onQueryChange("")
                        tab = DrawerTab.PRIVATE
                        askedPrivate = true
                        focusManager.clearFocus()
                        keyboard?.hide()
                        if (space?.locked == true) lockPrivateSpace(context, false)
                    }
                }
                if (results.isEmpty() && shownFolders.isEmpty() && !listHidden && calculation == null && !privateLocked && !privateFound) {
                    item(key = "empty") {
                        T(
                            if (!loaded) "Loading…" else if (searching) "No app matches “${query.trim()}”" else "No apps",
                            Modifier.padding(horizontal = 30.dp, vertical = 20.dp), size = 16.sp, color = c.dim,
                        )
                    }
                }
                // The words typed can also go to the web (issue 31): one quiet line under the apps.
                if (searching) {
                    item(key = "web") {
                        T(
                            "Search the web for “${query.trim()}”  →",
                            Modifier.fillMaxWidth().press { searchWebFor(context, query) }
                                .padding(start = 30.dp, end = 30.dp, top = 16.dp, bottom = 12.dp),
                            size = 16.sp, color = c.dim, maxLines = 2, lineHeight = 22.sp,
                        )
                    }
                }
                item(key = "inset") {
                    Column {
                        VSpace(24.dp)
                        Box(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    }
                }
            }

            // A–Z scrubber on the right edge
            if (showIndex) {
                Column(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(34.dp)
                        .padding(vertical = 6.dp)
                        .pointerInput(letters) {
                            awaitEachGesture {
                                fun jump(y: Float) {
                                    val i = (y / size.height * letters.size).toInt().coerceIn(0, letters.lastIndex)
                                    val (letter, index) = letters[i]
                                    if (scrubbing != letter) {
                                        scrubbing = letter
                                        scope.launch { listState.scrollToItem(index) }
                                    }
                                }
                                val down = awaitFirstDown()
                                down.consume()
                                jump(down.position.y)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    change.consume()
                                    jump(change.position.y)
                                }
                                scrubbing = null
                            }
                        },
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    for ((letter, _) in letters) {
                        T(
                            letter.toString(), size = 10.sp,
                            color = if (scrubbing == letter) c.fg else c.faint,
                            weight = if (scrubbing == letter) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }

            var shownLetter by remember { mutableStateOf('A') }
            scrubbing?.let { shownLetter = it }
            val overlay by animateFloatAsState(if (scrubbing != null) 1f else 0f, tween(if (scrubbing != null) 90 else 260), label = "scrub")
            if (overlay > 0.01f) {
                Box(
                    Modifier.align(Alignment.Center).graphicsLayer { alpha = overlay }.size(92.dp).background(c.bg).border(1.dp, c.dim),
                    contentAlignment = Alignment.Center,
                ) {
                    T(shownLetter.toString(), size = 44.sp, weight = FontWeight.Light)
                }
            }
        }
    }

    if (sortDialog) {
        ChoiceDialog("Sort apps", DrawerSort.entries.map { it to it.label }, sort, { sortDialog = false }) { v ->
            Graph.settings.update { it.copy(drawerSort = v) }
        }
    }
}

/** How far a slow swipe down must go to close the drawer; a flick may be shorter, down to [FLICK_DISTANCE]. */
private val PULL_DISTANCE = 96.dp
private val FLICK_DISTANCE = 40.dp
/** Speed of a flick down that closes the drawer, in dp per second. */
private const val FLICK_SPEED = 1000f

/**
 * A swipe down that starts with [list] at its very top goes back home (issue 38). It watches on the
 * way down (Initial pass) and consumes nothing, so scrolling, taps and long-presses work as before.
 * A swipe that begins while the list is scrolled away is scrolling, even once it reaches the top;
 * one that starts from a finger held still past the long-press time is a menu. The A–Z scrubber
 * lies above the list and takes its own touches, so they never get here.
 */
private fun Modifier.swipeDownToClose(list: LazyListState, enabled: Boolean, isActive: () -> Boolean, onClose: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(list) {
        val pull = PULL_DISTANCE.toPx()
        val flick = FLICK_DISTANCE.toPx()
        val flickSpeed = FLICK_SPEED * density
        val slop = viewConfiguration.touchSlop
        val longPress = viewConfiguration.longPressTimeoutMillis
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!isActive() || list.canScrollBackward) return@awaitEachGesture
            val velocity = VelocityTracker()
            velocity.addPointerInputChange(down)
            var moving = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                velocity.addPointerInputChange(change)
                val moved = change.position - down.position
                val downwards = moved.y > 2 * abs(moved.x)
                if (!change.pressed) {
                    // Let go: a quick flick down counts although it covered less ground.
                    if (moving && downwards && moved.y > flick && velocity.calculateVelocity().y > flickSpeed && !list.canScrollBackward) onClose()
                    break
                }
                if (!moving && moved.getDistance() > slop) {
                    if (change.uptimeMillis - down.uptimeMillis >= longPress) break
                    moving = true
                }
                if (moving && downwards && moved.y > pull) {
                    if (!list.canScrollBackward) onClose()
                    break
                }
            }
        }
    }

/** "12 × 3 = 36", at the top of the results. A tap copies the answer. */
@Composable
private fun CalculationRow(calc: Calculation, onCopy: () -> Unit) {
    val c = LocalFocusColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .press(onClick = onCopy)
            .padding(start = ROW_START, end = 30.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        T("${calc.expression} = ${calc.result}", Modifier.weight(1f), size = 20.sp, maxLines = 3, lineHeight = 26.sp)
        T("Copy", size = 13.sp, color = c.dim, maxLines = 1)
    }
}

private fun copyAnswer(context: Context, calc: Calculation) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Result", calc.result))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
private fun SectionLabel(text: String, top: Int = 10) {
    Label(text, Modifier.padding(start = 30.dp, end = 30.dp, top = top.dp, bottom = 6.dp))
}

/** Where a row's name starts, and where an app's name inside an open folder starts: a step in. */
private val ROW_START = 30.dp
private val NESTED_START = 52.dp

/** Each folder's row and, while it is open, its apps and a line under the last of them. */
private fun LazyListScope.folderItems(
    folders: List<Pair<AppFolder, List<AppEntry>>>,
    open: Set<String>,
    settings: Settings,
    today: DayUsage?,
    indexShown: Boolean,
    onToggle: (String) -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onAppMenu: (AppEntry) -> Unit,
    onFolderMenu: (AppFolder) -> Unit,
) {
    for ((folder, inside) in folders) {
        val isOpen = folder.id in open
        item(key = "folder:" + folder.id) {
            FolderRow(folder, inside.size, isOpen, indexShown, { onToggle(folder.id) }) { onFolderMenu(folder) }
        }
        if (isOpen) {
            items(inside, key = { "in:" + folder.id + ":" + it.key }) { app ->
                AppRow(app, settings, today, indexShown, onLaunch, onAppMenu, start = NESTED_START, size = 18)
            }
            item(key = "end:" + folder.id) {
                Hairline(Modifier.padding(start = ROW_START, end = if (indexShown) 42.dp else 30.dp, top = 6.dp, bottom = 10.dp))
            }
        }
    }
}

/**
 * A folder in the list: its name, how many apps it holds here, and a "›" that turns down while it
 * is open. A tap opens or closes it in place; a long-press opens its menu.
 */
@Composable
private fun FolderRow(folder: AppFolder, count: Int, open: Boolean, indexShown: Boolean, onToggle: () -> Unit, onMenu: () -> Unit) {
    val c = LocalFocusColors.current
    val turn by animateFloatAsState(if (open) 90f else 0f, tween(180), label = "folder")
    Row(
        Modifier
            .fillMaxWidth()
            .press(onLongClick = onMenu, onClick = onToggle)
            .semantics { stateDescription = if (open) "Open" else "Closed" }
            .padding(start = ROW_START, end = if (indexShown) 42.dp else 30.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val name = if (hasColourGlyphs(folder.name)) Modifier.weight(1f).monochrome() else Modifier.weight(1f)
        T(folder.name, name, size = 20.sp, maxLines = 1)
        T(count.toString(), size = 13.sp, color = c.dim, maxLines = 1)
        T("›", Modifier.graphicsLayer { rotationZ = turn }, size = 20.sp, color = c.dim, maxLines = 1)
    }
}

@Composable
private fun AppRow(
    app: AppEntry,
    settings: Settings,
    today: DayUsage?,
    indexShown: Boolean,
    onLaunch: (AppEntry) -> Unit,
    onAppMenu: (AppEntry) -> Unit,
    start: Dp = ROW_START,
    size: Int = 20,
) {
    val c = LocalFocusColors.current
    val limit = remember(app.packageName, settings.appLimits, settings.timersEnabled, settings.socialDefaultMin, settings.gameDefaultMin) {
        Graph.limits.limitFor(app.packageName, settings)
    }
    val used = today?.perApp?.get(app.packageName) ?: 0L
    val spent = limit != null && used >= limit.millis && !Graph.limits.hasFreePass(app.packageName)

    Row(
        Modifier
            .fillMaxWidth()
            .press(onLongClick = { onAppMenu(app) }) { onLaunch(app) }
            .padding(start = start, end = if (indexShown) 42.dp else 30.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val name = if (hasColourGlyphs(app.label)) Modifier.weight(1f).monochrome() else Modifier.weight(1f)
        T(app.label, name, size = size.sp, color = if (spent) c.faint else c.fg, maxLines = 1)
        if (app.isWorkProfile) WorkBadge()
        ShortcutOwner(app, faded = spent)
        if (limit != null && settings.showUsageInDrawer) {
            T("${formatDuration(used)} / ${formatMinutes(limit.minutes)}", size = 13.sp, color = if (spent) c.faint else c.dim, maxLines = 1)
        }
    }
}

// ---- search ----------------------------------------------------------------------------------

private val MARKS = Regex("\\p{Mn}+")

/**
 * Latin letters that Unicode does not decompose into a base letter plus a mark, so stripping marks
 * leaves them as they are: "Łódź" would sort under '#' and never match "lodz" without this.
 */
private val UNDECOMPOSED = mapOf(
    'ł' to "l", 'đ' to "d", 'ø' to "o", 'ħ' to "h", 'ı' to "i",
    'ß' to "ss", 'æ' to "ae", 'œ' to "oe", 'þ' to "th",
)

internal fun normalize(text: String): String {
    val plain = MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase().trim()
    if (plain.none { it in UNDECOMPOSED }) return plain
    return buildString(plain.length) { plain.forEach { c -> append(UNDECOMPOSED[c] ?: c) } }
}

/**
 * Filters [apps] by [query]. Best matches first: name starts with the query, then a word in the
 * name starts with it, then it appears anywhere, then initials or capitals ("gm" finds Google Maps,
 * "fe" FairEmail; see [capitals]), and finally a loose in-order match for typos of three letters or more.
 */
fun searchApps(apps: List<AppEntry>, query: String, names: Map<String, String> = emptyMap()): List<AppEntry> =
    if (normalize(query).isEmpty()) apps else rankApps(apps, query, names).map { it.second }

/**
 * [searchApps] with each app's rank ([RANK_START] … [RANK_LOOSE]), best first. [names] and [caps]
 * hold each app's [normalize]d name and its [capitals] by [AppEntry.key], worked out once per list.
 */
fun rankApps(
    apps: List<AppEntry>,
    query: String,
    names: Map<String, String> = emptyMap(),
    caps: Map<String, String> = emptyMap(),
): List<Pair<Int, AppEntry>> =
    rankMatches(apps, normalize(query), { app -> caps[app.key] ?: capitals(app.label) }) { app -> names[app.key] ?: normalize(app.label) }

const val RANK_START = 0
const val RANK_WORD = 1
const val RANK_INSIDE = 2
const val RANK_INITIALS = 3
const val RANK_LOOSE = 4

/**
 * The ranking itself, on names already normalized; [q] too. Kept free of Android types so it can be
 * unit tested. [capitalsOf] gives an item's [capitals]; without it only word initials count.
 * A match by capitals ranks as initials, below every match by name, so it never hides one (issue 53).
 */
internal fun <T> rankMatches(items: List<T>, q: String, capitalsOf: ((T) -> String)? = null, nameOf: (T) -> String): List<Pair<Int, T>> {
    if (q.isEmpty()) return emptyList()
    val ranked = ArrayList<Pair<Int, T>>()
    for (item in items) {
        val name = nameOf(item)
        val words = name.split(*WORD_BREAKS).filter { it.isNotEmpty() }
        val rank = when {
            name.startsWith(q) -> RANK_START
            words.any { it.startsWith(q) } -> RANK_WORD
            name.contains(q) -> RANK_INSIDE
            words.size > 1 && words.map { it[0] }.joinToString("").startsWith(q) -> RANK_INITIALS
            capitalsOf != null && matchesCapitals(q, capitalsOf(item)) -> RANK_INITIALS
            q.length >= 3 && isSubsequence(q, name) -> RANK_LOOSE
            else -> continue
        }
        ranked += rank to item
    }
    return ranked.sortedBy { it.first } // stable: alphabetical within a rank
}

/**
 * The one app "Open when one app is left" opens, or null. Initials and loose in-order matches
 * widen the list for typos, but they must not hide an answer that is clear by name (issue 53):
 * when exactly one app has the query in its name, that is the one. Only when no name contains
 * the query does a single loose match count.
 */
internal fun <T> soleMatch(ranked: List<Pair<Int, T>>): T? {
    val byName = ranked.filter { it.first <= RANK_INSIDE }
    return byName.ifEmpty { ranked }.singleOrNull()?.second
}

/** What separates the words of a name, for ranking and for [capitals]. */
private val WORD_BREAKS = charArrayOf(' ', '-', '_', '.', ':')

/**
 * The letters a name can be typed by (issue 18): the first letter or digit of every word, and every
 * capital that follows a small letter. "FairEmail" → "fe", "Battery Monitor" → "bm",
 * "Tiny Tiny RSS" → "ttr", "WhatsApp" → "wa", "K-9 Mail" → "k9m". Read from the name as shown,
 * since normalizing lowercases it; accents are dropped and the result is [normalize]d like the names.
 */
internal fun capitals(label: String): String {
    val out = StringBuilder()
    var wordStart = true
    var afterSmall = false
    for (ch in Normalizer.normalize(label, Normalizer.Form.NFD)) {
        when {
            ch.category == CharCategory.NON_SPACING_MARK -> continue // an accent: "É" counts as "E"
            ch.isWhitespace() || ch in WORD_BREAKS -> { wordStart = true; afterSmall = false }
            wordStart -> if (ch.isLetterOrDigit()) {
                out.append(ch)
                wordStart = false
                afterSmall = ch.isLowerCase()
            }
            else -> {
                if (ch.isUpperCase() && afterSmall) out.append(ch)
                afterSmall = ch.isLowerCase()
            }
        }
    }
    return normalize(out.toString())
}

/**
 * Whether [q] (two letters or more) picks out [caps] in order, starting with the first one:
 * "tr" finds Tiny Tiny RSS ("ttr"), "gm" finds Google Play Music ("gpm"). The first letter has to
 * be the name's first: "pm" would also find Google Play Music, but letting every capital start a
 * match makes two-letter searches list half the phone.
 */
internal fun matchesCapitals(q: String, caps: String): Boolean =
    q.length >= 2 && caps.isNotEmpty() && q[0] == caps[0] && isSubsequence(q, caps)

private fun isSubsequence(needle: String, haystack: String): Boolean {
    var i = 0
    for (ch in haystack) if (i < needle.length && ch == needle[i]) i++
    return i == needle.length
}

/** First list position of every initial letter, in list order ('#' collects everything else). */
private fun letterIndex(apps: List<AppEntry>, offset: Int): List<Pair<Char, Int>> {
    val out = ArrayList<Pair<Char, Int>>()
    var last: Char? = null
    apps.forEachIndexed { i, app ->
        val first = normalize(app.label).firstOrNull()?.uppercaseChar()
        val letter = if (first != null && first in 'A'..'Z') first else '#'
        if (letter != last) {
            if (out.none { it.first == letter }) out += letter to (i + offset)
            last = letter
        }
    }
    return out
}
