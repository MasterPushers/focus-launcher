package com.focus.launcher.ui.home

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.focus.launcher.ui.components.T
import com.focus.launcher.ui.components.press
import com.focus.launcher.ui.theme.LocalFocusColors
import kotlinx.coroutines.awaitCancellation

/** When the next alarm rings (ms), from whichever clock app set it; null when none is set. No permission needed. */
private fun readNextAlarm(context: Context): Long? = try {
    context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime
} catch (_: Exception) {
    null
}

/**
 * The time of the next alarm while [enabled] (issue 22). Read once each time the home screen comes
 * into sight (one quick call to the system, nothing scanned), and again whenever the system says
 * the next alarm changed: that receiver is registered only while the screen is visible, never in
 * the manifest. Android tells other apps the time only; the alarm's name stays in the clock app.
 */
@Composable
fun rememberNextAlarm(enabled: Boolean): State<Long?> {
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    // Known from the first frame, so the line does not pop in a frame later.
    val first = remember { if (enabled) readNextAlarm(context) else null }
    return produceState(first, enabled, context, owner) {
        if (!enabled) {
            value = null
            return@produceState
        }
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = readNextAlarm(context)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    value = readNextAlarm(c)
                }
            }
            // A system broadcast: it reaches a receiver that other apps cannot send to.
            ContextCompat.registerReceiver(context, receiver, IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            try {
                awaitCancellation()
            } finally {
                context.unregisterReceiver(receiver)
            }
        }
    }
}

/**
 * "Alarm 07:00" ([alarmText]) under the clock, quiet like the date. Its own touch target: a tap
 * opens the alarms, whatever the clock's own tap was set to. [sidePadding] = 0 where the line has
 * to line up with the text above it in a narrow column (the split clock's half).
 */
@Composable
fun AlarmLine(text: String, size: TextUnit, onClick: () -> Unit, modifier: Modifier = Modifier, sidePadding: Dp = 12.dp) {
    T(text, modifier.press(onClick = onClick).padding(horizontal = sidePadding, vertical = 4.dp), size = size, color = LocalFocusColors.current.dim, maxLines = 1)
}
