package com.focus.launcher.ui.drawer

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focus.launcher.Graph
import com.focus.launcher.ui.TestTags
import com.focus.launcher.ui.components.T
import com.focus.launcher.ui.components.TabChip
import com.focus.launcher.ui.components.press
import com.focus.launcher.ui.theme.LocalFocusColors

/** The tabs over the app list: one per profile the phone has, Personal first. */
enum class DrawerTab(val label: String) { PERSONAL("Personal"), WORK("Work"), PRIVATE("Private") }

/**
 * Whether the Private tab is offered. There has to be a private space. While it is locked,
 * Android's "Hide private space when it's locked" takes the tab away, unless it has just been
 * looked for in the search: that is how a hidden private space is found, as in Android's own
 * launcher.
 */
internal fun showsPrivateTab(exists: Boolean, locked: Boolean, hiddenWhileLocked: Boolean, asked: Boolean): Boolean =
    exists && (!locked || !hiddenWhileLocked || asked)

/** Personal, Work, Private, as far as they exist. None at all with only the personal profile, as before. */
internal fun drawerTabs(hasWork: Boolean, hasPrivate: Boolean): List<DrawerTab> =
    if (!hasWork && !hasPrivate) {
        emptyList()
    } else {
        buildList {
            add(DrawerTab.PERSONAL)
            if (hasWork) add(DrawerTab.WORK)
            if (hasPrivate) add(DrawerTab.PRIVATE)
        }
    }

/** The chosen tab while it is offered; Personal once it is gone (the space locked and hidden, say). */
internal fun shownTab(chosen: DrawerTab, tabs: List<DrawerTab>): DrawerTab =
    if (chosen in tabs) chosen else DrawerTab.PERSONAL

private const val PRIVATE_SPACE = "private space"

/** True when the words typed name the private space: "priv", "private", "private sp", … */
internal fun looksForPrivateSpace(query: String): Boolean {
    val q = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    return q.length >= 4 && PRIVATE_SPACE.startsWith(q)
}

/** Asks Android to lock or unlock the private space; says so if it refused. */
internal fun lockPrivateSpace(context: Context, lock: Boolean) {
    if (!Graph.apps.setPrivateLocked(lock)) {
        Toast.makeText(context, if (lock) "Couldn't lock the private space" else "Couldn't unlock the private space", Toast.LENGTH_SHORT).show()
    }
}

/** The tab chips, inside the row under the search bar. */
@Composable
internal fun ProfileTabs(tabs: List<DrawerTab>, shown: DrawerTab, onPick: (DrawerTab) -> Unit) {
    for (tab in tabs) {
        val tag = if (tab == DrawerTab.PRIVATE) Modifier.testTag(TestTags.PRIVATE_TAB) else Modifier
        TabChip(tab.label, tab == shown, tag) { onPick(tab) }
    }
}

/** "Lock", where "Sort" is on the other tabs: private apps have no usage Focus can see to sort by. */
@Composable
internal fun PrivateLockButton(onLock: () -> Unit) {
    T(
        "Lock",
        Modifier.testTag(TestTags.PRIVATE_LOCK).press(onClick = onLock).padding(horizontal = 12.dp, vertical = 8.dp),
        size = 13.sp, maxLines = 1,
    )
}

/** The Private tab while the space is locked: one line, and "Unlock", which brings up Android's own lock screen. */
internal fun LazyListScope.privateLockedItem(onUnlock: () -> Unit) {
    item(key = "private:locked") {
        val c = LocalFocusColors.current
        Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
            T("Private space is locked", Modifier.padding(horizontal = 30.dp), size = 16.sp, color = c.dim)
            T(
                "Unlock",
                Modifier
                    .padding(start = 18.dp, top = 6.dp)
                    .testTag(TestTags.PRIVATE_UNLOCK)
                    .press(onClick = onUnlock)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                size = 20.sp, maxLines = 1,
            )
        }
    }
}

/** A search result: the private space itself, by name. Never its apps. */
internal fun LazyListScope.privateSearchItem(locked: Boolean, onOpen: () -> Unit) {
    item(key = "private:search") {
        val c = LocalFocusColors.current
        Row(
            Modifier
                .fillMaxWidth()
                .press(onClick = onOpen)
                .padding(start = 30.dp, end = 30.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            T("Private space", Modifier.weight(1f), size = 20.sp, maxLines = 1)
            if (locked) T("Locked", size = 13.sp, color = c.dim, maxLines = 1)
        }
    }
}
