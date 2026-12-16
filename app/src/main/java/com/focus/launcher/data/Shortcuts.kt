package com.focus.launcher.data

import java.text.Collator

/*
 * App shortcuts (issues 14 and 37), the parts that need no Android: how a shortcut is named inside
 * Focus, which of an app's shortcuts its menu shows, and how pinned ones join the app list.
 * [ShortcutRepository] reads them.
 *
 * A shortcut travels through Focus as an [AppEntry] whose key is a [shortcutKey] and whose package
 * is the app that published it. So the app's timer, its wall and its visits apply to the shortcut
 * exactly as to the app: a shortcut is never a way around a timer.
 */

private const val PREFIX = "shortcut:"

/** The most shortcuts an app's menu shows, as on other launchers. */
const val MENU_SHORTCUTS = 4

/** Of those, how many dynamic ones (a recent contact, the last chat) may take a fixed one's place. */
const val MENU_DYNAMIC = 2

/** What a shortcut's key holds: whose profile, which app, which of its shortcuts. */
data class ShortcutKey(val serial: Long, val packageName: String, val id: String)

/**
 * "shortcut:<user serial>:<package>:<id>". A package name never holds a colon and an id may, so
 * the id comes last. No app's key starts like this (theirs are "package/class").
 */
fun shortcutKey(serial: Long, packageName: String, id: String): String = "$PREFIX$serial:$packageName:$id"

fun isShortcutKey(key: String): Boolean = key.startsWith(PREFIX)

/** The parts of a [shortcutKey], or null when [key] is not one. */
fun parseShortcutKey(key: String): ShortcutKey? {
    if (!isShortcutKey(key)) return null
    val parts = key.substring(PREFIX.length).split(':', limit = 3)
    if (parts.size != 3) return null
    val serial = parts[0].toLongOrNull() ?: return null
    if (parts[1].isEmpty() || parts[2].isEmpty()) return null
    return ShortcutKey(serial, parts[1], parts[2])
}

/** The name Focus shows for a shortcut: its short label, else its long one, else its id. */
fun shortcutLabel(short: CharSequence?, long: CharSequence?, id: String): String =
    short?.toString()?.trim().orEmpty().ifEmpty { long?.toString()?.trim().orEmpty() }.ifEmpty { id }

/**
 * The shortcuts an app's menu shows, at most [max]: the fixed ones (declared in the app's manifest)
 * first, then the dynamic ones, each group in the app's own order ([rank]). When there are more,
 * up to [dynamic] dynamic shortcuts take the places of the last fixed ones, the way Android's own
 * launcher does it, so a recent contact still shows next to "New contact".
 */
fun <T> menuShortcuts(
    all: List<T>,
    fromManifest: (T) -> Boolean,
    rank: (T) -> Int,
    max: Int = MENU_SHORTCUTS,
    dynamic: Int = MENU_DYNAMIC,
): List<T> {
    val sorted = all.sortedWith(compareBy<T>({ !fromManifest(it) }, rank))
    if (sorted.size <= max) return sorted
    val out = ArrayList<T>(max)
    var dynamicCount = 0
    for (shortcut in sorted) {
        if (out.size < max) {
            out += shortcut
            if (!fromManifest(shortcut)) dynamicCount++
        } else if (!fromManifest(shortcut) && dynamicCount < dynamic) {
            dynamicCount++
            // The dynamic ones sit at the end, so this is the last fixed one.
            out.removeAt(out.size - dynamicCount)
            out += shortcut
        }
    }
    return out
}

/** The ids a package keeps pinned once [removed] is taken off: what `LauncherApps.pinShortcuts` is given. */
fun idsAfterRemoving(pinned: List<String>, removed: String): List<String> = pinned.filter { it != removed }.distinct()

/**
 * The app list's order: by name as people read it (case and accents aside), then by key. The same
 * order [AppRepository.apps] is in, so pinned shortcuts can be merged into it ([mergeSorted]).
 */
fun <T> byName(name: (T) -> String, key: (T) -> String): Comparator<T> {
    val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
    return Comparator { a, b -> collator.compare(name(a), name(b)).takeIf { it != 0 } ?: key(a).compareTo(key(b)) }
}

fun appListOrder(): Comparator<AppEntry> = byName({ it.label }, { it.key })

/**
 * Two lists, each already in [order], as one list in that order; on a tie the item of [a] comes
 * first. With nothing to add, [a] itself comes back, so the app list stays the same object.
 */
fun <T> mergeSorted(a: List<T>, b: List<T>, order: Comparator<in T>): List<T> {
    if (b.isEmpty()) return a
    if (a.isEmpty()) return b
    val out = ArrayList<T>(a.size + b.size)
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) {
        out += if (order.compare(b[j], a[i]) < 0) b[j++] else a[i++]
    }
    while (i < a.size) out += a[i++]
    while (j < b.size) out += b[j++]
    return out
}

/**
 * The profiles whose pinned shortcuts Focus lists: every one but the private space, whose apps
 * stay inside the drawer's Private tab.
 */
internal fun <T> shortcutProfiles(users: List<T>, kindOf: (T) -> ProfileKind): List<T> =
    users.filter { kindOf(it) != ProfileKind.PRIVATE }
