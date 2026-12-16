package com.focus.launcher

import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.PinItemRequest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focus.launcher.data.ProfileKind
import com.focus.launcher.data.darkFor
import com.focus.launcher.data.shortcutLabel
import com.focus.launcher.ui.drawer.PinShortcutCard
import com.focus.launcher.ui.theme.FocusTheme
import com.focus.launcher.ui.theme.applyCardWindow
import com.focus.launcher.ui.theme.systemDark

/**
 * "Add to home screen" in another app: a contact, a web page in a browser (issues 14 and 37).
 * Android asks the default home screen to confirm such a request; this card does. "Add" pins the
 * shortcut to Focus and it joins the app list ([com.focus.launcher.data.ShortcutRepository.pinned]).
 *
 * Shortcuts only. Focus hosts no widgets, so its manifest does not offer to confirm one, and a
 * widget request that arrives anyway is dropped. Like the visit card it never lingers: once out of
 * sight it is gone, and the request with it.
 */
class PinShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = pinRequest()
        val info = request?.shortcutInfo
        if (request == null || info == null) {
            finish()
            return
        }
        // The private space's apps stay inside its tab: nothing of it goes into the app list.
        if (Graph.shortcuts.kindOf(info.userHandle) == ProfileKind.PRIVATE) {
            Toast.makeText(this, "Shortcuts from the private space stay in it", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val label = shortcutLabel(info.shortLabel, info.longLabel, info.id)
        val owner = Graph.apps.labelForPackage(info.`package`)
        applyCardWindow(Graph.settings.value.darkFor(systemDark()))
        setContent {
            val settings by Graph.settings.flow.collectAsStateWithLifecycle()
            FocusTheme(settings, fill = false) {
                PinShortcutCard(label, owner, onAdd = { add(request, label) }, onCancel = { finish() })
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    private fun add(request: PinItemRequest, label: String) {
        val added = try {
            request.isValid && request.accept()
        } catch (_: Exception) {
            false
        }
        if (added) Graph.shortcuts.added()
        else Toast.makeText(this, "Couldn't add “$label”", Toast.LENGTH_SHORT).show()
        finish()
    }

    /** The shortcut Android asks about, or null: no request, a widget, or one that has gone stale. */
    private fun pinRequest(): PinItemRequest? = try {
        getSystemService(LauncherApps::class.java).getPinItemRequest(intent)
            ?.takeIf { it.requestType == PinItemRequest.REQUEST_TYPE_SHORTCUT && it.isValid }
    } catch (_: Exception) {
        null
    }
}
