package com.focus.launcher.ui.drawer

import com.focus.launcher.ui.drawer.DrawerTab.PERSONAL
import com.focus.launcher.ui.drawer.DrawerTab.PRIVATE
import com.focus.launcher.ui.drawer.DrawerTab.WORK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drawer's Personal / Work / Private tabs (issue 15). */
class ProfileTabsTest {
    @Test fun `only the personal profile, no tabs at all, as before`() {
        assertEquals(emptyList<DrawerTab>(), drawerTabs(hasWork = false, hasPrivate = false))
    }

    @Test fun `a tab per profile, personal first`() {
        assertEquals(listOf(PERSONAL, WORK), drawerTabs(hasWork = true, hasPrivate = false))
        assertEquals(listOf(PERSONAL, PRIVATE), drawerTabs(hasWork = false, hasPrivate = true))
        assertEquals(listOf(PERSONAL, WORK, PRIVATE), drawerTabs(hasWork = true, hasPrivate = true))
    }

    @Test fun `no private space, no Private tab`() {
        assertFalse(showsPrivateTab(exists = false, locked = false, hiddenWhileLocked = false, asked = true))
    }

    @Test fun `the Private tab shows locked and unlocked`() {
        assertTrue(showsPrivateTab(exists = true, locked = false, hiddenWhileLocked = false, asked = false))
        assertTrue(showsPrivateTab(exists = true, locked = true, hiddenWhileLocked = false, asked = false))
    }

    @Test fun `hidden while locked, it shows only once looked for, or unlocked`() {
        assertFalse(showsPrivateTab(exists = true, locked = true, hiddenWhileLocked = true, asked = false))
        assertTrue(showsPrivateTab(exists = true, locked = true, hiddenWhileLocked = true, asked = true))
        assertTrue(showsPrivateTab(exists = true, locked = false, hiddenWhileLocked = true, asked = false))
    }

    @Test fun `a tab that went away falls back to Personal`() {
        assertEquals(WORK, shownTab(WORK, listOf(PERSONAL, WORK, PRIVATE)))
        assertEquals(PRIVATE, shownTab(PRIVATE, listOf(PERSONAL, PRIVATE)))
        assertEquals(PERSONAL, shownTab(PRIVATE, listOf(PERSONAL, WORK))) // locked and hidden
        assertEquals(PERSONAL, shownTab(WORK, emptyList()))
    }

    @Test fun `the private space is found by its name`() {
        for (q in listOf("priv", "Private", " private ", "private sp", "PRIVATE  SPACE")) assertTrue(q, looksForPrivateSpace(q))
    }

    @Test fun `other words do not find it`() {
        // "pri" and "prime" are on the way to Prime Video; "space" alone is too vague.
        for (q in listOf("", "pr", "pri", "prime", "space", "private spaces", "my private")) assertFalse(q, looksForPrivateSpace(q))
    }
}
