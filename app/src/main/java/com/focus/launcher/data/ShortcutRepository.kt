package com.focus.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.ShortcutInfo
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Other apps' shortcuts, read from Android (issue 14). Only the default home screen may read and
 * start them ([LauncherApps.hasShortcutHostPermission]): while Focus is not the default home every
 * answer here is empty, and nothing in Focus changes.
 *
 * An app's own shortcuts (from its manifest, and the dynamic ones it keeps up to date) are read
 * when its long-press menu opens: [forMenu]. Each is an [AppEntry] with a [shortcutKey] and the
 * app's package, and opens through the app's timer gate ([com.focus.launcher.ui.launchApp]).
 */
class ShortcutRepository(context: Context, private val apps: () -> AppRepository) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val myUser: UserHandle = Process.myUserHandle()

    /** Every shortcut read so far, by key: lets the wall and the visit card open what was tapped. */
    private val known = ConcurrentHashMap<String, AppEntry>()

    /**
     * The shortcuts [app]'s menu shows, at most [MENU_SHORTCUTS]; empty unless Focus is the default
     * home. Blocking (Android is asked): call it off the main thread.
     */
    fun forMenu(app: AppEntry): List<AppEntry> {
        if (isShortcutKey(app.key)) return emptyList()
        val found = try {
            if (!launcherApps.hasShortcutHostPermission()) return emptyList()
            val query = ShortcutQuery()
                .setPackage(app.packageName)
                .setActivity(app.component)
                .setQueryFlags(ShortcutQuery.FLAG_MATCH_MANIFEST or ShortcutQuery.FLAG_MATCH_DYNAMIC)
            launcherApps.getShortcuts(query, app.user).orEmpty().filter { it.isEnabled }
        } catch (_: Exception) {
            // Not the default home after all, or the app's work profile is off or locked.
            return emptyList()
        }
        return menuShortcuts(found, { it.isDeclaredInManifest }, { it.rank }).map { entryFor(it, app.user, app.component) }
    }

    /**
     * The shortcut [key] names, for opening it once the wall or the visit card says yes. Null when
     * the key is not a shortcut's or its profile is gone.
     */
    fun byKey(key: String): AppEntry? {
        known[key]?.let { return it }
        val parts = parseShortcutKey(key) ?: return null
        val user = userManager.getUserForSerialNumber(parts.serial) ?: return null
        val label = apps().labelForPackage(parts.packageName)
        return AppEntry(
            key = key,
            packageName = parts.packageName,
            component = ComponentName(parts.packageName, ""),
            user = user,
            systemLabel = label,
            label = label,
            firstInstallTime = 0L,
            isSystem = false,
            category = AppCategory.OTHER,
            isWorkProfile = user != myUser,
        )
    }

    /**
     * Opens shortcut [entry] right now. False when it cannot be: the shortcut was removed or
     * disabled, its profile is off, or Focus is no longer the default home.
     */
    fun start(entry: AppEntry, options: Bundle?): Boolean {
        val parts = parseShortcutKey(entry.key) ?: return false
        return try {
            launcherApps.startShortcut(parts.packageName, parts.id, null, options, entry.user)
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * [info] as an entry of Focus: the publishing app's package (its timer applies), the shortcut's
     * label, and the app's own activity, so "App info" shows the app.
     */
    private fun entryFor(info: ShortcutInfo, user: UserHandle, fallbackActivity: ComponentName? = null): AppEntry {
        val pkg = info.`package`
        val key = shortcutKey(userManager.getSerialNumberForUser(user), pkg, info.id)
        val label = shortcutLabel(info.shortLabel, info.longLabel, info.id)
        val entry = AppEntry(
            key = key,
            packageName = pkg,
            component = info.activity ?: fallbackActivity ?: ComponentName(pkg, ""),
            user = user,
            systemLabel = label,
            label = label,
            // Never among "Installed in the last 24 hours".
            firstInstallTime = 0L,
            isSystem = false,
            category = apps().categoryOf(pkg),
            isWorkProfile = user != myUser,
        )
        known[key] = entry
        return entry
    }
}
