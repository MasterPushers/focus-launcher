package com.focus.launcher.ui.drawer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focus.launcher.Graph
import com.focus.launcher.data.AppEntry
import com.focus.launcher.data.DayUsage
import com.focus.launcher.data.Settings
import com.focus.launcher.data.isShortcutKey
import com.focus.launcher.ui.TestTags
import com.focus.launcher.ui.components.FocusButton
import com.focus.launcher.ui.components.FocusDialog
import com.focus.launcher.ui.components.Label
import com.focus.launcher.ui.components.MenuRow
import com.focus.launcher.ui.components.T
import com.focus.launcher.ui.components.VSpace
import com.focus.launcher.ui.components.hasColourGlyphs
import com.focus.launcher.ui.components.monochrome
import com.focus.launcher.ui.theme.LocalFocusColors
import com.focus.launcher.util.formatDuration
import com.focus.launcher.util.formatMinutes

/*
 * Shortcuts pinned to Focus from other apps (issues 14 and 37): a contact, a web page. They are
 * rows of the app list; these are the bits of screen that are theirs.
 */

/** Greys out colour emoji, which other apps can put into names. */
private fun Modifier.plainFor(text: String): Modifier = if (hasColourGlyphs(text)) monochrome() else this

/** After a pinned shortcut's name in the app list: the app it opens in. Nothing for an app. */
@Composable
internal fun ShortcutOwner(app: AppEntry, faded: Boolean) {
    if (!isShortcutKey(app.key)) return
    val owner = Graph.shortcuts.ownerLabel(app) ?: return
    val c = LocalFocusColors.current
    T(owner, Modifier.plainFor(owner), size = 13.sp, color = if (faded) c.faint else c.dim, maxLines = 1)
}

/**
 * The long-press menu of a pinned shortcut. The time and the timer it shows are its app's: the
 * shortcut opens behind that app's timer.
 */
@Composable
internal fun PinnedShortcutMenu(shortcut: AppEntry, settings: Settings, today: DayUsage?, onDismiss: () -> Unit) {
    val owner = Graph.shortcuts.ownerLabel(shortcut) ?: shortcut.packageName
    val used = today?.perApp?.get(shortcut.packageName)
    val limit = Graph.limits.limitFor(shortcut.packageName, settings)
    val status = buildList {
        add("Opens in $owner")
        if (used != null && used > 0) add("${formatDuration(used)} today")
        if (limit != null) add("limit ${formatMinutes(limit.minutes)}")
    }.joinToString("  ·  ")

    FocusDialog(onDismiss, title = shortcut.label, subtitle = status) {
        MenuRow("Remove shortcut") {
            Graph.shortcuts.remove(shortcut)
            onDismiss()
        }
        MenuRow("App info", detail = owner) {
            Graph.apps.openAppInfo(shortcut)
            onDismiss()
        }
    }
}

/**
 * Asks whether to add a shortcut another app wants on the home screen
 * ([com.focus.launcher.PinShortcutActivity]). The same see-through card as the visit card
 * (`ui/block/VisitScreen.kt`): a tap beside it and Back cancel.
 */
@Composable
fun PinShortcutCard(label: String, owner: String, onAdd: () -> Unit, onCancel: () -> Unit) {
    val c = LocalFocusColors.current
    BackHandler(onBack = onCancel)

    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(durationMillis = 260, easing = FastOutSlowInEasing)) }

    Box(Modifier.fillMaxSize().testTag(TestTags.PIN_CARD).graphicsLayer { alpha = entrance.value }) {
        Box(
            Modifier
                .matchParentSize()
                .background(c.bg.copy(alpha = 0.82f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Cancel", onClick = onCancel),
        )
        Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .graphicsLayer { translationY = (1f - entrance.value) * 18.dp.toPx() }
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(0.9f)
                    .background(c.bg)
                    .border(1.dp, c.faint)
                    // A tap on the card itself, between its buttons, is not a tap beside it.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 24.dp, vertical = 26.dp),
            ) {
                Label(owner, Modifier.plainFor(owner))
                VSpace(12.dp)
                T("Add “$label” to your apps?", Modifier.plainFor(label), size = 24.sp, weight = FontWeight.Light, lineHeight = 31.sp)
                VSpace(8.dp)
                T("You'll find it in the app list.", size = 14.sp, color = c.faint, lineHeight = 20.sp)
                VSpace(26.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FocusButton("Cancel", Modifier.weight(1f), onClick = onCancel)
                    FocusButton("Add", Modifier.weight(1f), primary = true, onClick = onAdd)
                }
            }
        }
    }
}
