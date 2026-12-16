package com.focus.launcher.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focus.launcher.data.CALENDAR_ALL
import com.focus.launcher.data.CalendarInfo
import com.focus.launcher.data.chosenCalendarKeys
import com.focus.launcher.ui.components.DialogButtons
import com.focus.launcher.ui.components.FocusDialog
import com.focus.launcher.ui.components.Hairline
import com.focus.launcher.ui.components.T
import com.focus.launcher.ui.components.UnderlinedField
import com.focus.launcher.ui.theme.LocalFocusColors

/**
 * Picks the calendar shown on the home screen: one with a tap, as always, or several shown together
 * (issue 47: your own, birthdays, holidays), ticked one by one after "Show several together…".
 * Phones with a few Google accounts easily carry a dozen calendars, half of them called
 * "Holidays", so the list can be searched by calendar or account name, and every entry says how
 * many events it has coming up: the quickest way to recognise the one you live in.
 */
@Composable
internal fun CalendarPickerDialog(
    calendars: List<CalendarInfo>,
    upcomingCounts: Map<String, Int>,
    /** What the home screen shows now: calendar keys, or [CALENDAR_ALL] alone. */
    selected: List<String>,
    workProfileBlocked: Boolean,
    onDismiss: () -> Unit,
    onPick: (List<String>) -> Unit,
) {
    val c = LocalFocusColors.current
    var query by remember { mutableStateOf(TextFieldValue("")) }
    // Several at once: a tap ticks a calendar on or off, "Done" saves. Already so when several are shown.
    var several by remember { mutableStateOf(selected.size > 1) }
    var ticked by remember { mutableStateOf(selected.filter { it != CALENDAR_ALL }.toSet()) }
    val shown = remember(calendars, query.text) {
        val q = query.text.trim()
        if (q.isEmpty()) calendars
        else calendars.filter { it.name.contains(q, ignoreCase = true) || it.account.contains(q, ignoreCase = true) }
    }

    FocusDialog(
        onDismiss,
        title = if (several) "Calendars to show" else "Calendar to show",
        subtitle = if (several) "Tap each one to show, then Done." else "Tap the one to show. Search by calendar or account name.",
        tall = true,
    ) {
        UnderlinedField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search calendars",
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
            imeAction = ImeAction.Search,
        )
        LazyColumn(Modifier.weight(1f)) {
            if (workProfileBlocked) {
                item(key = "work-note") {
                    Column {
                        T(
                            "Looking for your work calendar? This phone has a Work profile, and the organisation that manages " +
                                "it does not allow other apps to read its calendars, so they cannot be listed here. If you share " +
                                "your work calendar with one of your personal Google accounts, it appears in this list.",
                            Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            size = 13.sp, color = c.dim, lineHeight = 19.sp,
                        )
                        Hairline()
                    }
                }
            }
            if (!several && query.text.isBlank() && calendars.size > 1) {
                item(key = "several") {
                    Column {
                        CalendarRow("Show several together…", account = null, detail = null, selected = false) { several = true }
                        Hairline()
                    }
                }
            }
            items(shown, key = { it.key }) { calendar ->
                val count = upcomingCounts[calendar.key] ?: 0
                CalendarRow(
                    name = calendar.name,
                    account = calendar.account.takeIf { it.isNotEmpty() && it != calendar.name },
                    detail = if (count > 0) "$count upcoming" else "empty",
                    selected = calendar.key in (if (several) ticked else selected),
                ) {
                    if (several) {
                        ticked = if (calendar.key in ticked) ticked - calendar.key else ticked + calendar.key
                    } else {
                        onPick(listOf(calendar.key))
                        onDismiss()
                    }
                }
            }
            if (shown.isEmpty()) {
                item(key = "none") {
                    T("No calendar matches “${query.text.trim()}”.", Modifier.padding(horizontal = 24.dp, vertical = 16.dp), size = 15.sp, color = c.dim)
                }
            }
            if (query.text.isBlank()) {
                item(key = "all") {
                    CalendarRow("All calendars together", account = null, detail = null, selected = !several && CALENDAR_ALL in selected) {
                        onPick(listOf(CALENDAR_ALL))
                        onDismiss()
                    }
                }
            }
        }
        if (several) {
            DialogButtons(onDismiss, confirmLabel = "Done") {
                onPick(chosenCalendarKeys(calendars.map { it.key }, ticked))
                onDismiss()
            }
        }
    }
}

@Composable
private fun CalendarRow(name: String, account: String?, detail: String?, selected: Boolean, onClick: () -> Unit) {
    val c = LocalFocusColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            T(name, size = 17.sp, maxLines = 1)
            if (account != null) T(account, Modifier.padding(top = 2.dp), size = 12.sp, color = c.faint, maxLines = 1)
        }
        if (detail != null) T(detail, size = 12.sp, color = c.dim, maxLines = 1)
        if (selected) Box(Modifier.size(8.dp).background(c.fg, CircleShape))
    }
}
