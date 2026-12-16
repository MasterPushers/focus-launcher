package com.focus.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shortcut keys, names, and which shortcuts an app's menu shows (issues 14 and 37). */
class ShortcutsTest {
    @Test fun `a key gives back what it was made of`() {
        val key = shortcutKey(10, "com.android.contacts", "contact-42")
        assertTrue(isShortcutKey(key))
        assertEquals(ShortcutKey(10, "com.android.contacts", "contact-42"), parseShortcutKey(key))
    }

    @Test fun `an id may hold colons, slashes and hashes`() {
        val id = "webapp:https://example.org/a#b"
        assertEquals(ShortcutKey(0, "org.mozilla.firefox", id), parseShortcutKey(shortcutKey(0, "org.mozilla.firefox", id)))
    }

    @Test fun `app keys, folder entries and broken keys are not shortcuts`() {
        assertFalse(isShortcutKey("com.android.contacts/.Main"))
        assertNull(parseShortcutKey("com.android.contacts/.Main#10"))
        assertNull(parseShortcutKey("folder:abc"))
        assertNull(parseShortcutKey("shortcut:x:com.a:id"))
        assertNull(parseShortcutKey("shortcut:0:com.a"))
        assertNull(parseShortcutKey("shortcut:0::id"))
        assertNull(parseShortcutKey("shortcut:0:com.a:"))
    }

    @Test fun `the short label wins, then the long one, then the id`() {
        assertEquals("Mom", shortcutLabel(" Mom ", "Call Mom", "c1"))
        assertEquals("Call Mom", shortcutLabel("  ", "Call Mom", "c1"))
        assertEquals("c1", shortcutLabel(null, null, "c1"))
    }

    private data class S(val id: String, val manifest: Boolean, val rank: Int)

    private fun pick(vararg all: S) = menuShortcuts(all.toList(), { it.manifest }, { it.rank }).map { it.id }

    @Test fun `fixed shortcuts come first, each kind in the app's order`() {
        assertEquals(
            listOf("new", "search", "mom", "dad"),
            pick(S("dad", false, 1), S("search", true, 1), S("mom", false, 0), S("new", true, 0)),
        )
    }

    @Test fun `at most four`() {
        assertEquals(listOf("a", "b", "c", "d"), pick(S("e", true, 4), S("d", true, 3), S("c", true, 2), S("b", true, 1), S("a", true, 0)))
        assertEquals(listOf("a", "b", "c", "d"), pick(S("a", false, 0), S("b", false, 1), S("c", false, 2), S("d", false, 3), S("e", false, 4)))
    }

    @Test fun `two dynamic shortcuts take the places of the last fixed ones`() {
        val fixed = (0 until 5).map { S("s$it", true, it) }
        val recent = (0 until 3).map { S("d$it", false, it) }
        assertEquals(listOf("s0", "s1", "d0", "d1"), pick(*(fixed + recent).toTypedArray()))
        // One dynamic shortcut pushes out one fixed one.
        assertEquals(listOf("s0", "s1", "s2", "d0"), pick(*(fixed + recent.take(1)).toTypedArray()))
    }

    @Test fun `dynamic ones already in the first four are not added to`() {
        assertEquals(
            listOf("s0", "d0", "d1", "d2"),
            pick(S("s0", true, 0), S("d0", false, 0), S("d1", false, 1), S("d2", false, 2), S("d3", false, 3)),
        )
    }

    @Test fun `none stays none`() {
        assertEquals(emptyList<String>(), pick())
    }
}
