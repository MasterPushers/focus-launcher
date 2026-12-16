package com.focus.launcher.data

/*
 * App shortcuts (issues 14 and 37), the parts that need no Android: how a shortcut is named inside
 * Focus, and which of an app's shortcuts its menu shows. [ShortcutRepository] reads them.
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
