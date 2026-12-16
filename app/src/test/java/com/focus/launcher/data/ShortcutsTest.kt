package com.focus.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    @Test fun `removing one pin keeps the others, in order`() {
        assertEquals(listOf("a", "c"), idsAfterRemoving(listOf("a", "b", "c"), "b"))
        assertEquals(listOf("a", "b"), idsAfterRemoving(listOf("a", "b", "a"), "x"))
        assertEquals(emptyList<String>(), idsAfterRemoving(listOf("b"), "b"))
    }

    private val order = byName<Pair<String, String>>({ it.first }, { it.second })

    @Test fun `names are ordered as people read them, then by key`() {
        val sorted = listOf("b" to "1", "Éclair" to "2", "apple" to "3", "eclair" to "1", "Apple" to "0").sortedWith(order)
        // Case and accents do not count; the key settles a tie.
        assertEquals(listOf("Apple" to "0", "apple" to "3", "b" to "1", "eclair" to "1", "Éclair" to "2"), sorted)
    }

    @Test fun `pinned shortcuts are merged into the app list in its order`() {
        val apps = listOf("Calendar" to "a1", "Contacts" to "a2", "Phone" to "a3")
        val pinned = listOf("Alex" to "s1", "Mom" to "s2", "Weather" to "s3")
        assertEquals(
            listOf("Alex", "Calendar", "Contacts", "Mom", "Phone", "Weather"),
            mergeSorted(apps, pinned, order).map { it.first },
        )
    }

    @Test fun `on a tie the app comes first`() {
        val merged = mergeSorted(listOf("Mail" to "z"), listOf("mail" to "a"), compareBy<Pair<String, String>> { it.first.lowercase() })
        assertEquals(listOf("Mail" to "z", "mail" to "a"), merged)
    }

    @Test fun `with no pinned shortcuts the app list is the very same list`() {
        val apps = listOf("Calendar" to "a1")
        assertSame(apps, mergeSorted(apps, emptyList(), order))
        assertEquals(apps, mergeSorted(emptyList(), apps, order))
    }

    @Test
    fun privateSpaceShortcutsAreNeverListed() {
        val kinds = mapOf("me" to ProfileKind.PERSONAL, "work" to ProfileKind.WORK, "private" to ProfileKind.PRIVATE)
        assertEquals(listOf("me", "work"), shortcutProfiles(listOf("me", "work", "private")) { kinds.getValue(it) })
        assertEquals(listOf("me"), shortcutProfiles(listOf("me", "private")) { kinds.getValue(it) })
    }
}
