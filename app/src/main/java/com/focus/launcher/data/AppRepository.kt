package com.focus.launcher.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherUserInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings as SystemSettings
import android.telecom.TelecomManager
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap

/**
 * How Focus sorts apps for the automatic timers.
 *
 * Android's own label is too coarse to use directly: its "social" category officially covers
 * "messaging, communication, email, or social network apps" (the Play Store files Social,
 * Communication and Dating under it), so Gmail, Chrome and WhatsApp carry the same label as
 * Instagram. [AppRepository.categorize] splits that label apart.
 */
enum class AppCategory(val label: String) {
    /** Feeds, social networks, dating. Gets the automatic "social apps" limit. */
    SOCIAL("social media"),
    /** Whatever Android lists as a game. Gets the automatic "games" limit. */
    GAME("game"),
    /** Video and streaming. Has its own automatic limit, which is off unless switched on. */
    VIDEO("video"),
    /** Browsers, mail, messaging, calls, contacts. Tools; never limited automatically. */
    COMMUNICATION("communication"),
    /** Android says "social" but Focus cannot tell feed from tool. Not limited; offered in settings. */
    UNSURE("unsure"),
    OTHER("other"),
}

/** One launchable activity. Text only: the launcher never loads an icon. */
data class AppEntry(
    /** Stable id used in settings: flattened component, plus "#serial" for work-profile apps. */
    val key: String,
    val packageName: String,
    val component: ComponentName,
    val user: UserHandle,
    val systemLabel: String,
    /** What is shown: the user's custom name if they renamed the app, else [systemLabel]. */
    val label: String,
    val firstInstallTime: Long,
    val isSystem: Boolean,
    val category: AppCategory,
    val isWorkProfile: Boolean,
    /** When the package was last updated; lets the next start skip re-reading an unchanged label. */
    val updatedAt: Long = 0L,
    /** In Android 15's private space. Never a work app; only ever listed in [PrivateSpace.apps]. */
    val isPrivate: Boolean = false,
) {
    val isRenamed: Boolean get() = label != systemLabel
    /** In the phone's own profile: neither work nor private. */
    val isPersonal: Boolean get() = !isWorkProfile && !isPrivate
}

class AppRepository(
    private val context: Context,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val pm: PackageManager = context.packageManager
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val myUser: UserHandle = Process.myUserHandle()

    private val raw = MutableStateFlow<List<AppEntry>>(emptyList())
    private val categoryCache = ConcurrentHashMap<String, AppCategory>()

    // Declared before init {}: the first reload() starts on another thread while this object is
    // still being constructed.
    private val scanLock = Any()
    private val cacheFile = File(context.filesDir, "apps.json")

    @Volatile
    private var protectedCache: Set<String>? = null

    @Volatile
    private var homeCache: Set<String>? = null

    /** True for launchers (this one included). Cached: the timer service asks on every app switch. */
    fun isHomeApp(pkg: String): Boolean = (homeCache ?: homePackages().also { homeCache = it }).contains(pkg)

    /** Refreshed by every scan; see [findCommunicationApps]. */
    @Volatile
    private var communication: Set<String> = emptySet()

    private val _privateSpace = MutableStateFlow<PrivateSpace?>(null)
    /** Android 15's private space, or null: none, Android 14 or older, or Focus is not the default home app. */
    val privateSpace: StateFlow<PrivateSpace?> = _privateSpace

    /** The private space's user, as the last look at the profiles found it. */
    @Volatile
    private var privateUser: UserHandle? = null

    /** How many profiles that look found: Android shows one more to a launcher that becomes the default home app. */
    @Volatile
    private var seenProfiles = -1

    /** Locked, unlocked, created, removed: Android announces each, and the Private tab follows. */
    private val profileReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshPrivate()
    }

    private val _loaded = MutableStateFlow(false)
    /** False until the first scan finishes, so the UI can tell "loading" from "no apps". */
    val loaded: StateFlow<Boolean> = _loaded

    /** Every launchable app (hidden ones included), renamed and sorted for display. */
    val apps: StateFlow<List<AppEntry>> =
        combine(raw, settings.flow.map { it.renames }.distinctUntilChanged()) { list, renames ->
            val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
            list.map { e -> renames[e.key]?.let { e.copy(label = it) } ?: e }
                .sortedWith { a, b ->
                    val c = collator.compare(a.label, b.label)
                    if (c != 0) c else a.key.compareTo(b.key)
                }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val callback = object : LauncherApps.Callback() {
        // One app changed: look at that app only. A night of Play Store updates fires dozens of
        // these, and rescanning every label for each of them cost seconds of CPU apiece.
        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = refreshPackage(packageName, user)
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = refreshPackage(packageName, user)
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = refreshPackage(packageName, user)
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = bulkChange(user)
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = bulkChange(user)
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
                addAction(Intent.ACTION_PROFILE_ADDED)
                addAction(Intent.ACTION_PROFILE_REMOVED)
            }
            // Protected broadcasts: only the system can send them, so an exported receiver lets no
            // app in, and it hears every change whoever asked for it (Settings, the automatic
            // lock, Focus). Whatever arrives, the receiver only reads the state again from Android.
            context.registerReceiver(profileReceiver, filter, Context.RECEIVER_EXPORTED)
        }
        reload()
    }

    /** A whole profile came or went (a work profile switched on, the private space locked). */
    private fun bulkChange(user: UserHandle?) {
        scope.launch(Dispatchers.IO) { if (isPrivateUser(user)) refreshPrivate() else reload() }
    }

    /** Full scan. Runs at process start and for the rare bulk events (SD card, profile switched on). */
    fun reload() {
        scope.launch(Dispatchers.IO) {
            synchronized(scanLock) {
                // Show the list remembered from last time at once, then correct it.
                val remembered = readCache()
                if (raw.value.isEmpty() && remembered.isNotEmpty()) {
                    raw.value = remembered
                    _loaded.value = true
                }
                val fresh = scan(reuse = remembered.ifEmpty { raw.value })
                categoryCache.clear()
                // Recompute here, on the IO thread, so the UI never pays for these package queries.
                protectedCache = null
                protectedPackages()
                if (fresh != raw.value) {
                    raw.value = fresh
                    writeCache(fresh)
                }
                _loaded.value = true
            }
        }
    }

    private fun refreshPackage(packageName: String?, user: UserHandle?) {
        if (packageName == null || user == null) return reload()
        scope.launch(Dispatchers.IO) {
            // An app installed into or removed from the private space changes that list only.
            if (isPrivateUser(user)) return@launch refreshPrivate()
            synchronized(scanLock) {
                val untouched = raw.value.filterNot { it.packageName == packageName && it.user == user }
                communication = findCommunicationApps() // a newly installed browser or mail app counts at once
                val fresh = untouched + entriesFor(packageName, user, reuse = emptyMap())
                categoryCache.remove(packageName)
                protectedCache = null
                protectedPackages()
                if (fresh != raw.value) {
                    raw.value = fresh
                    writeCache(fresh)
                }
            }
        }
    }

    /** Lets go of everything that can be rebuilt; called when the system is short of memory. */
    fun trimMemory() {
        categoryCache.clear()
    }

    // ---- remembered app list -----------------------------------------------------------------

    private fun currentLocaleTag(): String = context.resources.configuration.locales[0].toLanguageTag()

    private fun writeCache(entries: List<AppEntry>) {
        try {
            val array = JSONArray()
            for (e in entries) {
                // What is in the private space is never written down (it never gets here either).
                if (e.isPrivate) continue
                array.put(JSONObject().apply {
                    put("c", e.component.flattenToString())
                    put("u", if (e.isWorkProfile) userManager.getSerialNumberForUser(e.user) else 0L)
                    put("l", e.systemLabel)
                    put("t", e.firstInstallTime)
                    put("m", e.updatedAt)
                    put("s", e.isSystem)
                    put("g", e.category.name)
                })
            }
            // Labels are translated, so they are only good for the language they were read in.
            cacheFile.writeText(JSONObject().put("v", 2).put("locale", currentLocaleTag()).put("apps", array).toString())
        } catch (_: Exception) {
        }
    }

    private fun readCache(): List<AppEntry> = try {
        val root = JSONObject(cacheFile.readText())
        val array = if (root.optString("locale") == currentLocaleTag()) root.getJSONArray("apps") else JSONArray()
        (0 until array.length()).mapNotNull { i ->
            val o = array.getJSONObject(i)
            val component = ComponentName.unflattenFromString(o.getString("c")) ?: return@mapNotNull null
            val serial = o.optLong("u", 0L)
            val user = (if (serial == 0L) myUser else userManager.getUserForSerialNumber(serial)) ?: return@mapNotNull null
            val label = o.getString("l")
            AppEntry(
                key = if (serial == 0L) component.flattenToString() else component.flattenToString() + "#" + serial,
                packageName = component.packageName,
                component = component,
                user = user,
                systemLabel = label,
                label = label,
                firstInstallTime = o.optLong("t"),
                isSystem = o.optBoolean("s"),
                category = AppCategory.entries.firstOrNull { it.name == o.optString("g") } ?: AppCategory.OTHER,
                isWorkProfile = serial != 0L,
                updatedAt = o.optLong("m"),
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Reads the launchable apps of every profile. Loading a label means opening that app's
     * resources, by far the slowest part (seconds for 200 apps), so a label is only loaded when
     * the app is new or has been updated since [reuse] was written.
     */
    private fun scan(reuse: List<AppEntry>): List<AppEntry> {
        communication = findCommunicationApps()
        homeCache = null
        val known = reuse.associateBy { it.key }
        val out = ArrayList<AppEntry>()
        var privateProfile: UserHandle? = null
        val profiles = profiles()
        for (user in profiles) {
            // The private space's apps never join this list: they go to the Private tab alone.
            if (kindOf(user) == ProfileKind.PRIVATE) privateProfile = user else out += entriesFor(null, user, known)
        }
        seenProfiles = profiles.size
        publishPrivate(privateProfile)
        return out
    }

    private fun profiles(): List<UserHandle> = try {
        launcherApps.profiles.ifEmpty { listOf(myUser) }
    } catch (_: Exception) {
        listOf(myUser)
    }

    /** One binder call. Below Android 15 there is no private space, and every other profile is work. */
    private fun kindOf(user: UserHandle): ProfileKind = launcherApps.kindOf(user)

    private fun isPrivateUser(user: UserHandle?): Boolean =
        user != null && user != myUser && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
            (user == privateUser || kindOf(user) == ProfileKind.PRIVATE)

    /** Looks at the private space again: whether there is one, locked or not, and its apps. */
    private fun refreshPrivate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        scope.launch(Dispatchers.IO) {
            synchronized(scanLock) {
                val profiles = profiles()
                seenProfiles = profiles.size
                publishPrivate(profiles.firstOrNull { kindOf(it) == ProfileKind.PRIVATE })
            }
        }
    }

    /** Called under [scanLock], off the main thread. */
    private fun publishPrivate(user: UserHandle?) {
        privateUser = user
        if (user == null) {
            _privateSpace.value = null
            return
        }
        fun locked() = try {
            userManager.isQuietModeEnabled(user)
        } catch (_: Exception) {
            true // when in doubt, locked: nothing is shown
        }
        val wasLocked = locked()
        var apps = if (placeOf(ProfileKind.PRIVATE, wasLocked) == AppPlace.PRIVATE_TAB) {
            sortedForDisplay(entriesFor(null, user, emptyMap(), inPrivateSpace = true))
        } else {
            emptyList()
        }
        // Locked while its apps were being read: show none of them.
        val isLocked = wasLocked || locked()
        if (isLocked) apps = emptyList()
        _privateSpace.value = PrivateSpace(user, isLocked, hiddenWhileLocked(user), apps)
    }

    /** "Hide private space when it's locked" in Android's settings. Android 16 tells launchers; 15 does not. */
    private fun hiddenWhileLocked(user: UserHandle): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        return try {
            launcherApps.getLauncherUserInfo(user)?.userConfig?.getBoolean(LauncherUserInfo.PRIVATE_SPACE_ENTRYPOINT_HIDDEN, false) == true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Checks that the Private tab still tells the truth, in case an announcement was missed: that
     * the space is still there (Android shows it only to the default home app, and Focus may just
     * have become it, or stopped being it), whether it is locked and whether Android wants it
     * hidden. Up to three binder calls, on Android 15 and newer only. Called when the drawer is
     * opened, off the main thread.
     */
    fun checkPrivateSpace() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val profiles = profiles()
        val current = _privateSpace.value
        if (current == null) {
            if (profiles.size != seenProfiles) refreshPrivate()
            return
        }
        val user = current.user
        if (user !in profiles) return refreshPrivate()
        val locked = try {
            userManager.isQuietModeEnabled(user)
        } catch (_: Exception) {
            true
        }
        if (locked != current.locked || hiddenWhileLocked(user) != current.hiddenWhileLocked) refreshPrivate()
    }

    /**
     * Asks Android to lock or unlock the private space. Unlocking shows the system's own PIN,
     * pattern or password screen when one is needed; the Private tab follows once it is done.
     * Android allows this to the default home app while it is in front. False if it refused.
     */
    fun setPrivateLocked(lock: Boolean): Boolean {
        val user = _privateSpace.value?.user ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        try {
            userManager.requestQuietModeEnabled(lock, user)
        } catch (_: Exception) {
            return false
        }
        // Gone from the screen at once, not when Android's announcement arrives.
        if (lock) _privateSpace.value = _privateSpace.value?.copy(locked = true, apps = emptyList())
        refreshPrivate()
        return true
    }

    private fun sortedForDisplay(list: List<AppEntry>): List<AppEntry> {
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        return list.sortedWith { a, b ->
            val c = collator.compare(a.label, b.label)
            if (c != 0) c else a.key.compareTo(b.key)
        }
    }

    private fun entriesFor(packageName: String?, user: UserHandle, reuse: Map<String, AppEntry>, inPrivateSpace: Boolean = false): List<AppEntry> {
        val activities = try {
            launcherApps.getActivityList(packageName, user)
        } catch (_: Exception) {
            emptyList()
        }
        val isMain = user == myUser
        val serial = if (isMain) 0L else userManager.getSerialNumberForUser(user)
        val updateTimes = HashMap<String, Long>()
        return activities.map { info ->
            val component = info.componentName
            val key = if (isMain) component.flattenToString() else component.flattenToString() + "#" + serial
            // Update times are only visible for this user's packages; work-profile labels are re-read.
            val updatedAt = if (!isMain) 0L else updateTimes.getOrPut(component.packageName) {
                try {
                    pm.getPackageInfo(component.packageName, 0).lastUpdateTime
                } catch (_: Exception) {
                    0L
                }
            }
            val remembered = reuse[key]?.takeIf { updatedAt != 0L && it.updatedAt == updatedAt }
            val label = remembered?.systemLabel
                ?: info.label?.toString()?.trim().orEmpty().ifEmpty { component.packageName }
            val appInfo = info.applicationInfo
            // Our own entry ("Focus Settings") stays in the list so settings are one search away.
            AppEntry(
                key = key,
                packageName = component.packageName,
                component = component,
                user = user,
                systemLabel = label,
                label = label,
                // Only "Installed in the last 24 hours" uses it, and private apps are never listed there.
                firstInstallTime = if (inPrivateSpace) 0L else info.firstInstallTime,
                isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                category = categorize(appInfo),
                isWorkProfile = !isMain && !inPrivateSpace,
                updatedAt = updatedAt,
                isPrivate = inPrivateSpace,
            )
        }
    }

    // ---- lookups ----------------------------------------------------------------------------

    /**
     * The app behind a settings key or a launch. Private apps are found too, while their space is
     * unlocked: the wall and the visit card open the very copy that was tapped.
     */
    fun byKey(key: String): AppEntry? =
        apps.value.firstOrNull { it.key == key } ?: _privateSpace.value?.apps?.firstOrNull { it.key == key }

    fun byPackage(pkg: String): AppEntry? =
        apps.value.firstOrNull { it.packageName == pkg && !it.isWorkProfile }
            ?: apps.value.firstOrNull { it.packageName == pkg }

    /** Display name for any package, including ones without a launcher entry or already uninstalled. */
    fun labelForPackage(pkg: String): String {
        byPackage(pkg)?.let { return it.label }
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    fun categoryOf(pkg: String): AppCategory {
        categoryCache[pkg]?.let { return it }
        val category = byPackage(pkg)?.category ?: try {
            categorize(pm.getApplicationInfo(pkg, 0))
        } catch (_: Exception) {
            AppCategory.OTHER
        }
        categoryCache[pkg] = category
        return category
    }

    /** One sentence on how [pkg] was sorted and why, shown to the user next to its timer. */
    fun describeCategory(pkg: String): String = when (categoryOf(pkg)) {
        AppCategory.SOCIAL -> "Focus treats this as social media: it is on its list of feeds, social networks and dating apps."
        AppCategory.GAME -> "Focus treats this as a game, because the Play Store lists it as one."
        AppCategory.VIDEO -> "Focus treats this as a video app."
        AppCategory.COMMUNICATION -> "Focus treats this as a communication tool (browser, mail, messenger, calls), so it never gets a limit by itself."
        AppCategory.UNSURE -> "Android files this under “social”, a label it also gives to mail and messengers. Focus is not sure, so it gets no limit by itself."
        AppCategory.OTHER -> "Not social media or a game, so it only gets a limit if you set one."
    }

    /**
     * Sorts one app. Order matters:
     *  1. a curated list of social networks wins over everything (many declare no category);
     *  2. games are taken from Android's label, which the Play Store sets reliably;
     *  3. video is a curated list plus Android's label;
     *  4. anything else Android calls "social" is a tool if it is a known communication app, or if
     *     the system says it can open web pages, send mail or SMS, or dial. Otherwise Focus does
     *     not guess: it is [AppCategory.UNSURE], left alone, and listed in settings for the user.
     */
    private fun categorize(info: ApplicationInfo): AppCategory {
        val pkg = info.packageName
        @Suppress("DEPRECATION")
        val flaggedGame = (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0
        return when {
            pkg in KNOWN_SOCIAL -> AppCategory.SOCIAL
            info.category == ApplicationInfo.CATEGORY_GAME || flaggedGame -> AppCategory.GAME
            pkg in KNOWN_VIDEO || info.category == ApplicationInfo.CATEGORY_VIDEO -> AppCategory.VIDEO
            info.category == ApplicationInfo.CATEGORY_SOCIAL ->
                if (pkg in KNOWN_COMMUNICATION || pkg in communication || COMMUNICATION_HINTS.any { it in pkg }) {
                    AppCategory.COMMUNICATION
                } else {
                    AppCategory.UNSURE
                }
            else -> AppCategory.OTHER
        }
    }

    /** Packages the system itself reports as browsers, mail clients, SMS apps or dialers. */
    private fun findCommunicationApps(): Set<String> {
        val out = HashSet<String>()
        val probes = listOf(
            // A generic web address only matches real browsers; apps that claim their own links
            // (instagram.com and the like) filter by host and do not match.
            Intent(Intent.ACTION_VIEW, "http://www.example.com".toUri()).addCategory(Intent.CATEGORY_BROWSABLE),
            Intent(Intent.ACTION_VIEW, "https://www.example.com".toUri()).addCategory(Intent.CATEGORY_BROWSABLE),
            Intent(Intent.ACTION_SENDTO, "mailto:".toUri()),
            Intent(Intent.ACTION_SENDTO, "smsto:".toUri()),
            Intent(Intent.ACTION_DIAL, "tel:".toUri()),
        )
        for (probe in probes) {
            try {
                pm.queryIntentActivities(probe, PackageManager.MATCH_ALL).forEach { out += it.activityInfo.packageName }
            } catch (_: Exception) {
            }
        }
        return out
    }

    /**
     * Packages that play music, by what they declare rather than by name: a media browser service
     * (what Android Auto and Bluetooth use to find players), the "music app" launcher category, or
     * the audio app category the Play Store sets. Asked only when the music picker opens; blocking.
     */
    fun musicPackages(): Set<String> {
        val out = HashSet<String>()
        try {
            pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0).forEach { out += it.serviceInfo.packageName }
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC), 0).forEach { out += it.activityInfo.packageName }
        } catch (_: Exception) {
        }
        for (app in apps.value) {
            try {
                if (pm.getApplicationInfo(app.packageName, 0).category == ApplicationInfo.CATEGORY_AUDIO) out += app.packageName
            } catch (_: Exception) {
            }
        }
        return out
    }

    /**
     * Packages that are calendar apps, for the calendar app picker (issues 17, 34): what the phone
     * would open as its calendar, and what takes "show this day", a new event or an event to show.
     */
    fun calendarPackages(): Set<String> {
        val out = HashSet<String>()
        val probes = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR),
            Intent(Intent.ACTION_VIEW, "content://com.android.calendar/time/0".toUri()),
            Intent(Intent.ACTION_INSERT).setType("vnd.android.cursor.dir/event"),
            Intent(Intent.ACTION_VIEW).setType("vnd.android.cursor.item/event"),
        )
        for (probe in probes) {
            try {
                pm.queryIntentActivities(probe, 0).forEach { out += it.activityInfo.packageName }
            } catch (_: Exception) {
            }
        }
        return out
    }

    /**
     * Apps that must never be walled off: this launcher, the dialer (emergency calls), system
     * settings (the way out of any misconfiguration) and other home screens.
     */
    fun canLimit(pkg: String): Boolean = pkg !in protectedPackages()

    fun protectedPackages(): Set<String> {
        protectedCache?.let { return it }
        val set = HashSet<String>()
        set += context.packageName
        set += "com.android.systemui"
        set += "com.android.settings"
        set += homePackages()
        try {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { set += it }
        } catch (_: Exception) {
        }
        pm.resolveActivity(Intent(Intent.ACTION_DIAL), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it != "android" }?.let { set += it }
        pm.resolveActivity(Intent(SystemSettings.ACTION_SETTINGS), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it != "android" }?.let { set += it }
        protectedCache = set
        return set
    }

    /**
     * Every installed home screen, this one included. Time on a home screen is not "screen time".
     *
     * The Settings app also declares a HOME activity (FallbackHome, shown for a moment while the
     * phone boots) at priority -1000. Taking it for a launcher made every minute spent in Settings
     * vanish from the day's total, so only real launchers, at normal priority, are returned.
     */
    fun homePackages(): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return pm.queryIntentActivities(intent, 0)
            .filter { it.priority >= 0 }
            .mapTo(HashSet()) { it.activityInfo.packageName }
            .apply { add(context.packageName) }
    }

    // ---- actions ----------------------------------------------------------------------------

    fun launch(entry: AppEntry, sourceBounds: Rect? = null, options: Bundle? = null): Boolean = try {
        launcherApps.startMainActivity(entry.component, entry.user, sourceBounds, options)
        true
    } catch (_: Exception) {
        false
    }

    fun openAppInfo(entry: AppEntry) {
        try {
            launcherApps.startAppDetailsActivity(entry.component, entry.user, null, null)
        } catch (_: Exception) {
        }
    }

    fun uninstall(entry: AppEntry) {
        val intent = Intent(Intent.ACTION_DELETE, "package:${entry.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!entry.isPersonal) intent.putExtra(Intent.EXTRA_USER, entry.user)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private companion object {
        /** Feeds, social networks and dating: where the scrolling happens. */
        val KNOWN_SOCIAL = setOf(
            "com.instagram.android", "com.instagram.lite", "com.instagram.barcelona",
            "com.facebook.katana", "com.facebook.lite",
            "com.twitter.android", "com.twitter.android.lite",
            "com.snapchat.android",
            "com.zhiliaoapp.musically", "com.zhiliaoapp.musically.go", "com.ss.android.ugc.trill",
            "com.reddit.frontpage",
            "com.pinterest",
            "com.linkedin.android",
            "com.tumblr",
            "com.discord",
            "com.bereal.ft",
            "org.joinmastodon.android",
            "xyz.blueskyweb.app",
            "com.quora.android",
            "in.mohalla.sharechat", "in.mohalla.video", "com.eterno.shortvideos",
            "com.vkontakte.android", "com.sina.weibo",
            "co.hinge.app", "com.tinder", "com.bumble.app", "com.okcupid.okcupid",
        )

        /** Video and streaming. */
        val KNOWN_VIDEO = setOf(
            "com.google.android.youtube", "app.revanced.android.youtube", "com.google.android.apps.youtube.kids",
            "com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus",
            "in.startv.hotstar", "com.jio.media.ondemand", "com.sonyliv", "com.graymatrix.did",
            "tv.twitch.android.app",
        )

        /** Tools that Android files under "social": never limited automatically. */
        val KNOWN_COMMUNICATION = setOf(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.thoughtcrime.securesms",
            "com.google.android.apps.messaging", "com.google.android.apps.dynamite", "com.facebook.orca",
            "com.viber.voip", "jp.naver.line.android", "com.tencent.mm",
            "com.google.android.gm", "com.microsoft.office.outlook", "ch.protonmail.android",
            "com.google.android.contacts", "com.google.android.dialer", "com.truecaller",
            "com.google.android.apps.tachyon", "us.zoom.videomeetings", "com.microsoft.teams", "com.Slack", "com.skype.raider",
            "com.android.chrome", "org.mozilla.firefox", "com.brave.browser", "com.microsoft.emmx",
            "com.opera.browser", "com.duckduckgo.mobile.android", "com.sec.android.app.sbrowser",
        )

        /** Package-name fragments that mark a communication tool nobody has listed yet. */
        val COMMUNICATION_HINTS = listOf("browser", "mail", "messag", ".sms", "contacts", "dialer")
    }
}
