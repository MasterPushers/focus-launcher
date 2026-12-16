package com.focus.launcher.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator

/**
 * A named group of apps (issue 64). It lives in the drawer, collapsed until tapped, and can be
 * pinned to the home screen among the fast apps. [apps] holds [AppEntry.key]s; an app is in at
 * most one folder. A folder whose last app is taken out is gone: folders only exist with apps in
 * them. Apps that are uninstalled or hidden stay in [apps] (as they do in the fast apps) and are
 * simply not shown; they come back with the app.
 */
data class AppFolder(val id: String, val name: String, val apps: List<String> = emptyList())

/**
 * A pinned folder is an entry of [Settings.favorites], so it takes one of the fast apps' places
 * and is ordered with them. App keys are flattened component names, which never contain a colon
 * (package names cannot), so this prefix can never be taken for an app.
 */
private const val FOLDER_PREFIX = "folder:"

const val MAX_FOLDER_NAME = 40

/** The [Settings.favorites] entry that pins folder [id] to the home screen. */
fun folderHomeKey(id: String): String = FOLDER_PREFIX + id

/** The folder id a [Settings.favorites] entry pins, or null when the entry is an app. */
fun folderIdOf(homeKey: String): String? = if (homeKey.startsWith(FOLDER_PREFIX)) homeKey.substring(FOLDER_PREFIX.length) else null

fun Settings.folder(id: String): AppFolder? = folders.firstOrNull { it.id == id }

/** The folder [appKey] is in, or null. */
fun Settings.folderOf(appKey: String): AppFolder? = folders.firstOrNull { appKey in it.apps }

fun Settings.isPinned(folderId: String): Boolean = folderHomeKey(folderId) in favorites

/** A fresh id: one more than the largest numeric id so far. Ids never change, names do. */
internal fun Settings.nextFolderId(): String =
    ((folders.mapNotNull { it.id.toIntOrNull() }.maxOrNull() ?: 0) + 1).toString()

private fun cleanName(name: String): String = name.trim().replace(Regex("\\s+"), " ").take(MAX_FOLDER_NAME)

/**
 * Puts [appKey] into a new folder called [name]. A folder of that name (in any case) already
 * there takes the app instead, so the same name never stands twice in the drawer. A blank name
 * changes nothing.
 */
fun Settings.createFolderWith(name: String, appKey: String): Settings {
    val clean = cleanName(name)
    if (clean.isEmpty()) return this
    folders.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { return moveToFolder(appKey, it.id) }
    val created = AppFolder(nextFolderId(), clean, emptyList())
    return copy(folders = folders + created).moveToFolder(appKey, created.id)
}

/**
 * Moves [appKey] into folder [folderId], at its end, out of whichever folder held it before (a
 * folder left empty by that is removed). Unknown folder, or already there: nothing changes.
 */
fun Settings.moveToFolder(appKey: String, folderId: String): Settings {
    val target = folder(folderId) ?: return this
    if (appKey in target.apps) return this
    val next = removeFromFolder(appKey)
    return next.copy(folders = next.folders.map { if (it.id == folderId) it.copy(apps = it.apps + appKey) else it })
}

/** Takes [appKey] out of its folder. The folder goes when that was its last app, and leaves the home screen with it. */
fun Settings.removeFromFolder(appKey: String): Settings {
    val from = folderOf(appKey) ?: return this
    val left = from.apps - appKey
    return if (left.isEmpty()) deleteFolder(from.id)
    else copy(folders = folders.map { if (it.id == from.id) it.copy(apps = left) else it })
}

/** A blank name keeps the old one. */
fun Settings.renameFolder(id: String, name: String): Settings {
    val clean = cleanName(name)
    if (clean.isEmpty()) return this
    return copy(folders = folders.map { if (it.id == id) it.copy(name = clean) else it })
}

/** Removes the folder; its apps go back to the list, and the home screen loses it. */
fun Settings.deleteFolder(id: String): Settings =
    copy(folders = folders.filterNot { it.id == id }, favorites = favorites - folderHomeKey(id))

/** Puts the folder on the home screen, after the fast apps, if there is room. */
fun Settings.pinFolder(id: String): Settings {
    if (folder(id) == null || isPinned(id) || favorites.size >= MAX_FAVORITES) return this
    return copy(favorites = favorites + folderHomeKey(id))
}

fun Settings.unpinFolder(id: String): Settings = copy(favorites = favorites - folderHomeKey(id))

/**
 * The entries of [Settings.favorites] that stand for something: an installed app ([isInstalled])
 * or a folder that exists. What the home screen counts against [MAX_FAVORITES].
 */
fun Settings.shownFavorites(isInstalled: (String) -> Boolean): List<String> =
    favorites.filter { key -> folderIdOf(key)?.let { folder(it) != null } ?: isInstalled(key) }

/** Folders in the order the drawer shows them: by name, the way the apps are sorted. */
fun List<AppFolder>.sortedByName(): List<AppFolder> {
    val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
    return sortedWith { a, b -> collator.compare(a.name, b.name).takeIf { it != 0 } ?: a.id.compareTo(b.id) }
}

/** The drawer's list split in two: the folders with what each of them holds, and the apps in no folder. */
data class FolderGrouping<T>(val folders: List<Pair<AppFolder, List<T>>>, val loose: List<T>)

/**
 * Sorts [items] (already in the order they are shown) into [folders]. Each folder keeps the
 * items' order and only the items present, so a folder shows what the current tab and the hidden
 * apps leave of it; a folder with nothing left is left out. Everything else stays loose, in order.
 */
fun <T> groupIntoFolders(items: List<T>, folders: List<AppFolder>, keyOf: (T) -> String): FolderGrouping<T> {
    if (folders.isEmpty()) return FolderGrouping(emptyList(), items)
    val home = HashMap<String, String>()
    for (f in folders) for (key in f.apps) home.putIfAbsent(key, f.id)
    val inFolder = HashMap<String, MutableList<T>>()
    val loose = ArrayList<T>(items.size)
    for (item in items) {
        val id = home[keyOf(item)]
        if (id == null) loose += item else inFolder.getOrPut(id) { ArrayList() } += item
    }
    val grouped = folders.mapNotNull { f -> inFolder[f.id]?.let { f to it as List<T> } }
    return FolderGrouping(grouped, loose)
}

// ---- JSON ------------------------------------------------------------------------------------

internal fun List<AppFolder>.toJson(): JSONArray = JSONArray().also { array ->
    for (f in this) array.put(JSONObject().put("id", f.id).put("name", f.name).put("apps", JSONArray(f.apps)))
}

/**
 * Reads what [toJson] wrote, forgiving: entries without an id or a name are dropped, a repeated id
 * keeps its first folder, an app named by two folders stays in the first, and a folder left with
 * no apps is dropped (folders only exist with apps in them).
 */
internal fun foldersFromJson(array: JSONArray?): List<AppFolder> {
    if (array == null) return emptyList()
    val out = ArrayList<AppFolder>()
    val ids = HashSet<String>()
    val placed = HashSet<String>()
    for (i in 0 until array.length()) {
        val o = array.optJSONObject(i) ?: continue
        val id = o.optString("id").trim()
        val name = cleanName(o.optString("name"))
        if (id.isEmpty() || name.isEmpty() || !ids.add(id)) continue
        val keys = o.optJSONArray("apps")
        val apps = if (keys == null) emptyList() else (0 until keys.length()).mapNotNull { j ->
            keys.optString(j).takeIf { it.isNotEmpty() && placed.add(it) }
        }
        if (apps.isNotEmpty()) out += AppFolder(id, name, apps)
    }
    return out
}
