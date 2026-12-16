package com.focus.launcher.ui.block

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focus.launcher.data.Settings
import com.focus.launcher.data.VisitRules
import com.focus.launcher.ui.TestTags
import com.focus.launcher.ui.components.FocusButton
import com.focus.launcher.ui.components.Label
import com.focus.launcher.ui.components.ProgressLine
import com.focus.launcher.ui.components.T
import com.focus.launcher.ui.components.VSpace
import com.focus.launcher.ui.theme.LocalFocusColors
import com.focus.launcher.util.formatDuration
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The three faces of the visit card (issues 65, 66, 67). */
enum class VisitCard {
    /** Before a visit: "are you sure?", the wait, how long to stay. */
    PAUSE,

    /** A visit ran out with the app in front: "continue?", the wait, how much longer. */
    ENDED,

    /** Locked after a visit: how long for, and "Go back". */
    LOCKED,
}

data class VisitRequest(
    val card: VisitCard,
    val packageName: String,
    val label: String,
    val appKey: String?,
    /**
     * True when the card sits over the app itself (raised by the timer service): closing it goes
     * home, choosing a length just reveals the app. False when it sits over Focus, which the app
     * has not opened from yet: closing it simply leaves, choosing a length starts the app.
     */
    val overApp: Boolean,
    /** Minutes of the visit that ran out ([VisitCard.ENDED]); 0 when not known. */
    val visitMinutes: Int = 0,
    /** What is left of today's limit, or -1 when not known. */
    val leftMs: Long = -1,
    /** When the lock runs out ([VisitCard.LOCKED]). */
    val lockedUntil: Long = 0,
    /** From settings: shows the card, changes nothing. */
    val preview: Boolean = false,
)

/** How much of the app (or home screen) behind still shows through the backdrop. */
private const val BACKDROP_ALPHA = 0.82f

/**
 * A card over a dimmed, see-through backdrop: the app (or the home screen) stays visible behind
 * it. Closing is always the big button; a tap beside the card and Back close it too. Choosing how
 * long to stay only unlocks once the wait, drawn as a line filling up, is over.
 */
@Composable
fun VisitScreen(request: VisitRequest, settings: Settings, onClose: () -> Unit, onChoose: (minutes: Int) -> Unit) {
    val c = LocalFocusColors.current
    BackHandler(onBack = onClose)

    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(durationMillis = 260, easing = FastOutSlowInEasing)) }

    Box(
        Modifier
            .fillMaxSize()
            .testTag(TestTags.VISIT_CARD)
            .graphicsLayer { alpha = entrance.value },
    ) {
        // The backdrop: a tap beside the card closes it, as "Close" does. A sibling of the card,
        // not its parent, so the card's text is not merged into this one "Close" for TalkBack.
        Box(
            Modifier
                .matchParentSize()
                .background(c.bg.copy(alpha = BACKDROP_ALPHA))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close", onClick = onClose),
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
                Label(if (request.preview) "Preview  ·  ${request.label}" else request.label)
                VSpace(12.dp)
                when (request.card) {
                    VisitCard.LOCKED -> Locked(request, onClose)
                    VisitCard.PAUSE, VisitCard.ENDED -> Ask(request, settings, onClose, onChoose)
                }
            }
        }
    }
}

@Composable
private fun Ask(request: VisitRequest, settings: Settings, onClose: () -> Unit, onChoose: (minutes: Int) -> Unit) {
    val c = LocalFocusColors.current
    val ended = request.card == VisitCard.ENDED
    if (ended) {
        T(
            if (request.visitMinutes > 0) "Your ${minutes(request.visitMinutes)} are up." else "Your visit is over.",
            size = 15.sp, color = c.dim,
        )
        VSpace(6.dp)
    }
    // The requester's own words (issues 65 and 66).
    T(
        if (ended) "Are you sure you want to continue?" else "Are you sure you want to open this app?",
        size = 24.sp, weight = FontWeight.Light, lineHeight = 31.sp,
    )
    if (request.leftMs >= 0) {
        VSpace(8.dp)
        T("${formatDuration(request.leftMs)} of today's limit left", size = 14.sp, color = c.faint)
    }

    val seconds = settings.pauseSeconds.coerceAtLeast(0)
    var wait by remember(request) { mutableIntStateOf(seconds) }
    // The line follows the clock, not an animation: with animations switched off (Developer options,
    // "Remove animations") an animation jumps to its end and the line would be full at once. In that
    // case it fills in one step per second instead of moving smoothly.
    val context = LocalContext.current
    val stepped = remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val filled = remember(request) { mutableFloatStateOf(if (seconds == 0) 1f else 0f) }
    LaunchedEffect(request) {
        if (seconds > 0) launch {
            val start = withFrameMillis { it }
            val total = seconds * 1_000f
            while (filled.floatValue < 1f) {
                val f = ((withFrameMillis { it } - start) / total).coerceAtMost(1f)
                filled.floatValue = if (stepped && f < 1f) floor(f * seconds) / seconds else f
            }
        }
        while (wait > 0) {
            delay(1_000)
            wait--
        }
    }
    val ready = wait <= 0

    VSpace(24.dp)
    ProgressLine({ filled.floatValue })
    VSpace(18.dp)
    Label(
        when {
            !ready -> "Choose in ${wait}s"
            ended -> "Continue for"
            else -> "Open for"
        },
        color = if (ready) c.dim else c.faint,
    )
    VSpace(10.dp)
    // Up to three in a row; four as two rows of two, so "30 min" never has to be cut short.
    val options = settings.visitOptions.sorted().take(4)
    for ((i, row) in options.chunked(if (options.size == 4) 2 else 3).withIndex()) {
        if (i > 0) VSpace(10.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (m in row) {
                FocusButton("$m min", Modifier.weight(1f), enabled = ready, horizontalPadding = 8.dp) { onChoose(m) }
            }
        }
    }
    VSpace(14.dp)
    FocusButton("Close ${request.label}", Modifier.fillMaxWidth(), primary = true, onClick = onClose)
}

@Composable
private fun Locked(request: VisitRequest, onClose: () -> Unit) {
    val c = LocalFocusColors.current
    val now by produceState(System.currentTimeMillis(), request) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }
    val left = VisitRules.minutesLeft(now, request.lockedUntil)
    T(
        if (left > 0) "${request.label} is locked for $left more ${if (left == 1) "minute" else "minutes"}"
        else "${request.label} can be opened again",
        size = 24.sp, weight = FontWeight.Light, lineHeight = 31.sp,
    )
    VSpace(8.dp)
    T("Focus locks it for a while after each visit (Settings, App timers).", size = 14.sp, color = c.faint, lineHeight = 20.sp)
    VSpace(26.dp)
    FocusButton("Go back", Modifier.fillMaxWidth(), primary = true, onClick = onClose)
}

private fun minutes(n: Int) = if (n == 1) "1 minute" else "$n minutes"
