package com.focus.launcher.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focus.launcher.ui.components.T
import com.focus.launcher.ui.components.focusTextStyle
import com.focus.launcher.ui.components.hasColourGlyphs
import com.focus.launcher.ui.components.monochrome
import com.focus.launcher.ui.components.press
import com.focus.launcher.ui.theme.LocalFocusColors
import com.focus.launcher.ui.theme.LocalTextScale

// Checklists in the home note (issue 28, discussion 63). A line that starts with "[ ] " (open) or
// "[x] " / "[X] " (done), also after Markdown's "- ", is an item; every other line is plain text.
// The note is stored exactly as typed, so it stays plain text that any notes app and a settings
// backup understand: ticking an item changes the one character between its brackets, nothing else.

/** One line of the note. [index] is its place among all the note's lines; [text] is without the marker. */
internal data class NoteLine(val index: Int, val text: String, val item: Boolean = false, val done: Boolean = false)

/** Where the "[" of a checklist marker is in [line] (0, or 2 after "- "); -1 if the line is no item. */
private fun markerAt(line: String): Int = when {
    isMarker(line, 0) -> 0
    line.startsWith("- ") && isMarker(line, 2) -> 2
    else -> -1
}

private fun isMarker(line: String, at: Int): Boolean =
    line.length >= at + 4 && line[at] == '[' && line[at + 1] in " xX" && line[at + 2] == ']' && line[at + 3] == ' '

/** The note's lines as the home screen shows them. Empty lines at the end are left out. */
internal fun noteLines(note: String): List<NoteLine> {
    val lines = note.split('\n')
    val last = lines.indexOfLast { it.isNotBlank() }
    return lines.subList(0, last + 1).mapIndexed { i, raw ->
        val line = raw.removeSuffix("\r")
        val at = markerAt(line)
        if (at < 0) NoteLine(i, line) else NoteLine(i, line.substring(at + 4), item = true, done = line[at + 1] != ' ')
    }
}

/** The note's lines, or null when none of them is a checklist item: such a note is drawn as before. */
internal fun checklistOf(note: String): List<NoteLine>? = noteLines(note).takeIf { lines -> lines.any { it.item } }

/**
 * [note] with the item on line [index] ticked if it was open, and opened if it was ticked. Every
 * other character stays as it was; a line that is not an item leaves the note unchanged.
 */
internal fun toggleNoteLine(note: String, index: Int): String {
    val lines = note.split('\n').toMutableList()
    val line = lines.getOrNull(index) ?: return note
    val at = markerAt(line)
    if (at < 0) return note
    val mark = if (line[at + 1] == ' ') 'x' else ' '
    lines[index] = line.substring(0, at + 1) + mark + line.substring(at + 2)
    return lines.joinToString("\n")
}

/**
 * The note line by line, once it holds a checklist. An item shows its brackets as typed text, "[ ]"
 * or "[x]"; a done one is struck through and fainter. A tap on an item ticks it then and there; a
 * tap on a plain line falls through to the section, which opens the editor. Each line is one row
 * as tall as a line of the plain note, so the home screen's height rule ([maxLines] lines) holds.
 * What is too long ends in "…", and so does the last row when lines below it are left out.
 */
@Composable
internal fun NoteChecklistLines(lines: List<NoteLine>, maxLines: Int, onToggle: (Int) -> Unit, onLongClick: () -> Unit) {
    val c = LocalFocusColors.current
    // The plain note's line height (20sp, times the text-size setting), as HomeScreen counts it.
    val rowHeight = with(LocalDensity.current) { (20f * LocalTextScale.current).sp.toDp() }
    val shown = lines.take(maxLines)
    shown.forEachIndexed { i, line ->
        val cut = i == shown.lastIndex && lines.size > shown.size
        val color = if (line.done) c.faint else c.dim
        val text = buildAnnotatedString {
            if (line.item) append(' ')
            withStyle(SpanStyle(textDecoration = if (line.done) TextDecoration.LineThrough else null)) { append(line.text) }
            if (cut) append('…')
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = rowHeight)
                .then(
                    if (!line.item) Modifier
                    else Modifier
                        .press(onLongClick = onLongClick) { onToggle(line.index) }
                        .semantics {
                            role = Role.Checkbox
                            toggleableState = ToggleableState(line.done)
                        },
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (line.item) {
                // "[x]" is the wider of the two and sets the width, so open and done items line up.
                // The brackets are not read out: the row says "checked" or "not checked" instead.
                Box(Modifier.clearAndSetSemantics {}) {
                    T("[x]", size = 14.sp, color = Color.Transparent, maxLines = 1)
                    T(if (line.done) "[x]" else "[ ]", size = 14.sp, color = color, maxLines = 1)
                }
            }
            BasicText(
                text,
                Modifier.weight(1f).then(if (hasColourGlyphs(line.text)) Modifier.monochrome() else Modifier),
                style = focusTextStyle(14.sp, color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
