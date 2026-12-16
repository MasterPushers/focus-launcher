package com.focus.launcher.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.focus.launcher.Graph
import com.focus.launcher.data.AppEntry
import com.focus.launcher.ui.components.AppPickerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What [com.focus.launcher.data.Settings.calendarApp] = "" opens: whatever the phone uses as its calendar. */
private const val PHONE_CALENDAR = "Phone's calendar"

/** The chosen calendar app's name, for settings; "Phone's calendar" when none is chosen or it is gone. */
fun calendarAppLabel(key: String, apps: List<AppEntry>): String = apps.firstOrNull { it.key == key }?.label ?: PHONE_CALENDAR

/**
 * The app a tap on the calendar opens (issues 17, 34). Only calendar apps are listed (see
 * [com.focus.launcher.data.AppRepository.calendarPackages], read on IO when the list opens);
 * "All apps…" is there for one that declares nothing. "Phone's calendar" is what it always did.
 */
@Composable
fun CalendarAppPicker(apps: List<AppEntry>, subtitle: String?, onDismiss: () -> Unit) {
    var calendars by remember { mutableStateOf<Set<String>?>(null) }
    var all by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { calendars = withContext(Dispatchers.IO) { Graph.apps.calendarPackages() } }
    val found = calendars
    AppPickerDialog(
        title = "Calendar app",
        subtitle = subtitle,
        apps = if (all || found == null) (if (all) apps else emptyList()) else apps.filter { it.packageName in found },
        onDismiss = onDismiss,
        leading = listOf(PHONE_CALENDAR to { Graph.settings.update { it.copy(calendarApp = "") } }),
        more = if (all || found == null) null else "All apps…" to { all = true },
        onPick = { app -> Graph.settings.update { it.copy(calendarApp = app.key) } },
    )
}
