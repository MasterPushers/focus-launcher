package com.focus.launcher.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Checklist lines in the home note: which lines are items, and ticking one without touching the rest. */
class NoteChecklistTest {

    @Test fun `a note without items is drawn as before`() {
        assertNull(checklistOf("Call the bank\nBuy milk"))
        assertNull(checklistOf(""))
        assertNull(checklistOf("\n\n"))
    }

    @Test fun `every accepted marker makes an item`() {
        val lines = noteLines("[ ] one\n[x] two\n[X] three\n- [ ] four\n- [x] five\n- [X] six")
        assertEquals(
            listOf(
                NoteLine(0, "one", item = true, done = false),
                NoteLine(1, "two", item = true, done = true),
                NoteLine(2, "three", item = true, done = true),
                NoteLine(3, "four", item = true, done = false),
                NoteLine(4, "five", item = true, done = true),
                NoteLine(5, "six", item = true, done = true),
            ),
            lines,
        )
    }

    @Test fun `near misses are plain text`() {
        val notItems = listOf("[ ]milk", "[]  milk", "[ ]", "[x]", " [ ] milk", "-[ ] milk", "* [ ] milk", "[y] milk", "[  ] milk", "- [ ]")
        for (line in notItems) assertEquals(line, NoteLine(0, line), noteLines(line).single())
    }

    @Test fun `plain lines and items mix, and indexes count every line`() {
        val lines = checklistOf("Today\n\n[ ] milk\nbread later\n[x] post")!!
        assertEquals(
            listOf(
                NoteLine(0, "Today"),
                NoteLine(1, ""),
                NoteLine(2, "milk", item = true),
                NoteLine(3, "bread later"),
                NoteLine(4, "post", item = true, done = true),
            ),
            lines,
        )
    }

    @Test fun `empty lines at the end are not shown`() {
        assertEquals(listOf(NoteLine(0, "a", item = true)), noteLines("[ ] a\n\n  \n"))
    }

    @Test fun `a Windows line end is not part of the item`() {
        assertEquals(listOf(NoteLine(0, "milk", item = true), NoteLine(1, "eggs", item = true, done = true)), noteLines("[ ] milk\r\n[x] eggs"))
    }

    @Test fun `ticking changes only the mark`() {
        val note = "Today\n[ ] milk\n- [ ] eggs [ ] twice\n[x] post"
        assertEquals("Today\n[x] milk\n- [ ] eggs [ ] twice\n[x] post", toggleNoteLine(note, 1))
        assertEquals("Today\n[ ] milk\n- [x] eggs [ ] twice\n[x] post", toggleNoteLine(note, 2))
        assertEquals("Today\n[ ] milk\n- [ ] eggs [ ] twice\n[ ] post", toggleNoteLine(note, 3))
    }

    @Test fun `a capital X opens too, and ticking again writes a small x`() {
        assertEquals("- [ ] a", toggleNoteLine("- [X] a", 0))
        assertEquals("- [x] a", toggleNoteLine(toggleNoteLine("- [X] a", 0), 0))
    }

    @Test fun `two taps give back the same text, line ends and spacing included`() {
        val note = "  first\r\n[ ] milk  \r\n\n[x] post\n"
        assertEquals(note, toggleNoteLine(toggleNoteLine(note, 1), 1))
        assertEquals("  first\r\n[x] milk  \r\n\n[x] post\n", toggleNoteLine(note, 1))
    }

    @Test fun `a plain line or a line that is not there leaves the note alone`() {
        val note = "Today\n[ ] milk"
        assertSame(note, toggleNoteLine(note, 0))
        assertSame(note, toggleNoteLine(note, 5))
        assertSame(note, toggleNoteLine(note, -1))
    }
}
