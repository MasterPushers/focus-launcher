package com.focus.launcher.ui.drawer

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.focus.launcher.Graph
import com.focus.launcher.data.AppEntry
import com.focus.launcher.data.AppFolder
import com.focus.launcher.data.MAX_FAVORITES
import com.focus.launcher.data.Settings
import com.focus.launcher.data.deleteFolder
import com.focus.launcher.data.folder
import com.focus.launcher.data.folderHomeKey
import com.focus.launcher.data.folderIdOf
import com.focus.launcher.data.folderOf
import com.focus.launcher.data.isPinned
import com.focus.launcher.data.moveToFolder
import com.focus.launcher.data.pinFolder
import com.focus.launcher.data.removeFromFolder
import com.focus.launcher.data.renameFolder
import com.focus.launcher.data.shownFavorites
import com.focus.launcher.data.sortedByName
import com.focus.launcher.data.unpinFolder
import com.focus.launcher.ui.components.ChoiceDialog
import com.focus.launcher.ui.components.ConfirmDialog
import com.focus.launcher.ui.components.FocusDialog
import com.focus.launcher.ui.components.MenuRow
import com.focus.launcher.ui.components.TextInputDialog

private enum class FolderSub { NONE, RENAME, DELETE, REPLACE }

/**
 * The long-press menu of a folder, in the drawer and on the home screen alike (issue 64): put it
 * on the home screen or take it off, rename it, delete it (its apps go back to the list).
 */
@Composable
fun FolderMenu(folder: AppFolder, settings: Settings, apps: List<AppEntry>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var sub by remember { mutableStateOf(FolderSub.NONE) }
    val home = settings.shownFavorites { key -> apps.any { it.key == key } }
    val pinned = settings.isPinned(folder.id)
    val count = apps.count { it.key in folder.apps && it.key !in settings.hidden }

    when (sub) {
        FolderSub.NONE -> FocusDialog(onDismiss, title = folder.name, subtitle = if (count == 1) "Folder · 1 app" else "Folder · $count apps") {
            MenuRow(if (pinned) "Remove from home screen" else "Add to home screen", detail = "${home.size} / $MAX_FAVORITES") {
                when {
                    pinned -> {
                        Graph.settings.update { it.unpinFolder(folder.id) }
                        onDismiss()
                    }
                    home.size >= MAX_FAVORITES -> sub = FolderSub.REPLACE
                    else -> {
                        Graph.settings.update { it.pinFolder(folder.id) }
                        Toast.makeText(context, "${folder.name} is on your home screen", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }
            }
            MenuRow("Rename") { sub = FolderSub.RENAME }
            MenuRow("Delete folder") { sub = FolderSub.DELETE }
        }

        FolderSub.RENAME -> TextInputDialog(
            title = "Rename folder",
            initial = folder.name,
            placeholder = "Name",
            onDismiss = onDismiss,
        ) { name -> Graph.settings.update { it.renameFolder(folder.id, name) } }

        FolderSub.DELETE -> ConfirmDialog(
            title = "Delete “${folder.name}”?",
            message = "Its apps go back to the list. Nothing is uninstalled.",
            confirmLabel = "Delete",
            onDismiss = onDismiss,
        ) { Graph.settings.update { it.deleteFolder(folder.id) } }

        // Home is full: the folder takes the place of one of what is there, as an app would.
        FolderSub.REPLACE -> ChoiceDialog(
            title = "Fast apps are full",
            subtitle = "Choose the one ${folder.name} should replace.",
            options = home.map { key -> key to homeLabel(key, settings, apps) },
            selected = null,
            onDismiss = onDismiss,
        ) { replaced ->
            Graph.settings.update { s -> s.copy(favorites = home.map { key -> if (key == replaced) folderHomeKey(folder.id) else key }) }
        }
    }
}

/**
 * "Folder" in an app's menu: the folders there are, a new one, or out of the one it is in. An
 * app is in one folder at a time, so choosing another one moves it.
 */
@Composable
internal fun FolderPicker(app: AppEntry, settings: Settings, onNewFolder: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val current = settings.folderOf(app.key)
    val folders = remember(settings.folders) { settings.folders.sortedByName() }
    FocusDialog(onDismiss, title = "Folder", subtitle = "Where ${app.label} sits in the app list. One folder at a time.") {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            for (f in folders) {
                MenuRow(f.name, selected = f.id == current?.id) {
                    if (f.id != current?.id) {
                        Graph.settings.update { it.moveToFolder(app.key, f.id) }
                        goneToast(context, current)
                    }
                    onDismiss()
                }
            }
        }
        MenuRow("New folder…", onClick = onNewFolder)
        if (current != null) {
            MenuRow("Take out of the folder") {
                Graph.settings.update { it.removeFromFolder(app.key) }
                goneToast(context, current)
                onDismiss()
            }
        }
    }
}

/** A folder that loses its last app is gone; say so, since it vanishes from the drawer and maybe home. */
internal fun goneToast(context: Context, left: AppFolder?) {
    if (left != null && left.apps.size == 1) {
        Toast.makeText(context, "“${left.name}” was left empty and is gone", Toast.LENGTH_SHORT).show()
    }
}

/** What a home screen entry is called in a list: an app's name, or a folder's name marked as one. */
internal fun homeLabel(key: String, settings: Settings, apps: List<AppEntry>): String =
    folderIdOf(key)?.let { id -> settings.folder(id)?.let { "${it.name}  (folder)" } }
        ?: apps.firstOrNull { it.key == key }?.label ?: key
