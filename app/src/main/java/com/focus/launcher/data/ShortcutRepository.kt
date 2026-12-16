package com.focus.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.ShortcutInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Other apps' shortcuts, read from Android (issues 14 and 37). Only the default home screen may
 * read and start them ([LauncherApps.hasShortcutHostPermission]): while Focus is not the default
 * home every answer here is empty, and nothing in Focus changes.
 *
 * - An app's own shortcuts (from its manifest, and the dynamic ones it keeps up to date) are read
 *   when its long-press menu opens: [forMenu].
 * - Shortcuts pinned to Focus ("Add to home screen" in a contact, a web page; confirmed on
 *   [com.focus.launcher.PinShortcutActivity]) are rows of the app list: [pinned].
 *
 * Each is an [AppEntry] with a [shortcutKey] and the publishing app's package, and opens through
 * that app's timer gate ([com.focus.launcher.ui.launchApp]).
 */
class ShortcutRepository(
    context: Context,
    private val scope: CoroutineScope,
    private val apps: () -> AppRepository,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val myUser: UserHandle = Process.myUserHandle()
    private val lock = Any()

    private val _pinned = MutableStateFlow<List<AppEntry>>(emptyList())

    /**
     * The shortcuts pinned to Focus that can be opened, as rows of the app list, in its order.
     * Android keeps them (a pinned shortcut belongs to the home screen that accepted it); Focus
     * reads them at the start, again when Android says a package's shortcuts changed, and when
     * profiles come and go. One that is disabled (its web page was deleted) or whose app is off is
     * left out; an app's removal takes its shortcuts with it. A paused work profile shows none, nor
     * does a profile Android cannot answer for. Empty while Focus is not the default home.
     */
    val pinned: StateFlow<List<AppEntry>> = _pinned.asStateFlow()

    /** A shortcut Focus has read, and the name of the app it opens in. */
    private class Known(val entry: AppEntry, val owner: String)

    /** Every shortcut read so far, by key: lets the wall and the visit card open what was tapped. */
    private val known = ConcurrentHashMap<String, Known>()

    /** Whether Focus could read shortcuts at the last look: whether it was the default home. */
    @Volatile
    private var host = false

    /** A profile could not be read at the last look (still locked after a restart, say): look again on return. */
    @Volatile
    private var incomplete = false

    private val callback = object : LauncherApps.Callback() {
        // Only the default home is told; Android sends the ids alone, so the package is read again.
        override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) = refresh(packageName, user)
        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = refresh(packageName, user)
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = refresh(packageName, user)
        // Switched off or on again: its shortcuts go or come back.
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = refresh(packageName, user)
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = reload()
    }

    /** A work profile paused or resumed, unlocked, removed: Android says so with these, not through [callback]. */
    private val profileChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = reload()
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            // Profiles of every kind, the private space (Android 15) too.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                addAction(Intent.ACTION_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
            }
        }
        ContextCompat.registerReceiver(context, profileChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        reload()
    }

    /** Reads every pinned shortcut again, in every profile. */
    fun reload() {
        scope.launch(Dispatchers.IO) {
            synchronized(lock) {
                host = try {
                    launcherApps.hasShortcutHostPermission()
                } catch (_: Exception) {
                    false
                }
                if (!host) {
                    _pinned.value = emptyList()
                    return@synchronized
                }
                val users = try {
                    shortcutProfiles(launcherApps.profiles.ifEmpty { listOf(myUser) }) { kindOf(it) }
                } catch (_: Exception) {
                    listOf(myUser)
                }
                var failed = false
                // A paused profile shows nothing; one that cannot be read right now shows nothing either.
                val fresh = users.filter { it == myUser || !isPaused(it) }.flatMap { user ->
                    pinnedOf(null, user) ?: emptyList<AppEntry>().also { failed = true }
                }
                incomplete = failed
                _pinned.value = if (host) fresh.sortedWith(appListOrder()) else emptyList()
            }
        }
    }

    /**
     * On every return to the home screen. Costs nothing once Focus is the default home and every
     * profile could be read (Android then reports each change); until then it looks again, so that
     * pins show up as soon as they can.
     */
    fun recheck() {
        if (!host || incomplete) reload()
    }

    /** A shortcut was just pinned on Focus's card: show it now rather than when Android reports it. */
    fun added() = reload()

    /** One package's pinned shortcuts in one profile, read again. */
    private fun refresh(packageName: String?, user: UserHandle?) {
        if (packageName == null || user == null) return reload()
        if (!host) return
        scope.launch(Dispatchers.IO) {
            synchronized(lock) {
                val fresh = if (user != myUser && isPaused(user)) emptyList() else pinnedOf(packageName, user)
                if (fresh == null) incomplete = true
                val rest = _pinned.value.filterNot { it.packageName == packageName && it.user == user }
                _pinned.value = if (host) (rest + fresh.orEmpty()).sortedWith(appListOrder()) else emptyList()
            }
        }
    }

    /**
     * Takes [entry] off the app list, at once, and unpins it: Android keeps the package's other
     * pins and forgets this one.
     */
    fun remove(entry: AppEntry) {
        val parts = parseShortcutKey(entry.key) ?: return
        _pinned.update { list -> list.filterNot { it.key == entry.key } }
        scope.launch(Dispatchers.IO) {
            synchronized(lock) {
                try {
                    // All of this package's pins, also those Focus does not show (disabled ones).
                    val query = ShortcutQuery()
                        .setPackage(parts.packageName)
                        .setQueryFlags(ShortcutQuery.FLAG_MATCH_PINNED or ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
                    val ids = launcherApps.getShortcuts(query, entry.user).orEmpty().map { it.id }
                    launcherApps.pinShortcuts(parts.packageName, idsAfterRemoving(ids, parts.id), entry.user)
                } catch (_: Exception) {
                }
            }
            // If Android refused, the row comes back.
            refresh(parts.packageName, entry.user)
        }
    }

    /**
     * The shortcuts [app]'s menu shows, at most [MENU_SHORTCUTS]; empty unless Focus is the default
     * home. Blocking (Android is asked): call it off the main thread.
     */
    fun forMenu(app: AppEntry): List<AppEntry> {
        // A private-space app's menu only opens, looks up or uninstalls it (see AppMenu).
        if (isShortcutKey(app.key) || app.isPrivate) return emptyList()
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

    /** The name of the app shortcut [entry] opens in; null for an app. */
    fun ownerLabel(entry: AppEntry): String? = if (isShortcutKey(entry.key)) known[entry.key]?.owner else null

    /**
     * The shortcut [key] names, for opening it once the wall or the visit card says yes. Null when
     * the key is not a shortcut's or its profile is gone.
     */
    fun byKey(key: String): AppEntry? {
        known[key]?.let { return it.entry }
        val parts = parseShortcutKey(key) ?: return null
        val user = userManager.getUserForSerialNumber(parts.serial) ?: return null
        if (kindOf(user) == ProfileKind.PRIVATE) return null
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
     * The kind of profile [user] is. Shortcuts of the private space are never read, pinned or
     * listed: its apps stay inside the drawer's Private tab (issue 15).
     */
    fun kindOf(user: UserHandle): ProfileKind =
        if (user == myUser) ProfileKind.PERSONAL else runCatching { launcherApps.kindOf(user) }.getOrDefault(ProfileKind.WORK)

    /** A work profile switched off, or a private space locked: nothing in it can be opened. */
    private fun isPaused(user: UserHandle): Boolean = try {
        userManager.isQuietModeEnabled(user)
    } catch (_: Exception) {
        true
    }

    /**
     * The pinned shortcuts of [packageName] (null: of every package) in [user] that can be opened.
     * Null when Android would not say: the profile is off or locked, or Focus is no longer the
     * default home ([host] then turns false).
     */
    private fun pinnedOf(packageName: String?, user: UserHandle): List<AppEntry>? = try {
        val query = ShortcutQuery().setQueryFlags(ShortcutQuery.FLAG_MATCH_PINNED)
        if (packageName != null) query.setPackage(packageName)
        val appOn = HashMap<String, Boolean>()
        fun isOn(pkg: String) = appOn.getOrPut(pkg) { runCatching { launcherApps.isPackageEnabled(pkg, user) }.getOrDefault(true) }
        launcherApps.getShortcuts(query, user).orEmpty()
            .filter { it.isPinned && it.isEnabled && isOn(it.`package`) }
            .map { entryFor(it, user) }
    } catch (_: SecurityException) {
        host = false
        null
    } catch (_: Exception) {
        null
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
        known[key] = Known(entry, apps().labelForPackage(pkg))
        return entry
    }
}
