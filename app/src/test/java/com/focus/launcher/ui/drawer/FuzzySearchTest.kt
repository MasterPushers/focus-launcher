package com.focus.launcher.ui.drawer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding an app by its capitals (issue 18): "fe" finds FairEmail. Labels as the phone shows them. */
class FuzzySearchTest {
    private val apps = listOf(
        "Battery Monitor", "Calculator", "FairEmail", "Feeder", "Files by Google", "Gmail",
        "Google Maps", "Google Play Music", "K-9 Mail", "Tiny Tiny RSS", "Translate", "WhatsApp",
    )

    private fun rank(query: String, labels: List<String> = apps) =
        rankMatches(labels, normalize(query), { capitals(it) }) { normalize(it) }

    private fun find(query: String) = rank(query).map { it.second }

    @Test fun `capitals are word starts and a capital after a small letter`() {
        assertEquals("fe", capitals("FairEmail"))
        assertEquals("bm", capitals("Battery Monitor"))
        assertEquals("ttr", capitals("Tiny Tiny RSS"))
        assertEquals("wa", capitals("WhatsApp"))
        assertEquals("k9m", capitals("K-9 Mail"))
        assertEquals("fbg", capitals("Files by Google"))
        assertEquals("g", capitals("gmail"))
        // A word may start after punctuation; a digit after a capital is no capital.
        assertEquals("cccv", capitals("(Calc) CamelCase-v2"))
    }

    @Test fun `accents are dropped from capitals`() {
        assertEquals("ed", capitals("ÉcoleDirecte"))
        // A decomposed accent (the letter, then the mark) must not hide the capital after it.
        assertEquals("cb", capitals("CaféBar"))
        assertEquals("lm", capitals("ŁódźMaps"))
    }

    @Test fun `the examples from the issue`() {
        assertTrue("FairEmail" in find("fe"))
        assertTrue("Battery Monitor" in find("bm"))
        assertTrue("Tiny Tiny RSS" in find("tr"))
    }

    @Test fun `a match by capitals ranks below every match by name`() {
        // "Feeder" starts with "fe"; FairEmail matches only by its capitals.
        assertEquals(listOf(RANK_START to "Feeder", RANK_INITIALS to "FairEmail"), rank("fe"))
        assertEquals(listOf("Translate", "Tiny Tiny RSS"), find("tr"))
    }

    @Test fun `a capital may be skipped but the match starts with the first`() {
        assertTrue("Google Play Music" in find("gm"))
        assertTrue("Google Play Music" in find("gpm"))
        assertFalse("Google Play Music" in find("pm"))
    }

    @Test fun `one letter is not a match by capitals`() {
        assertFalse(matchesCapitals("f", "fe"))
        assertTrue(matchesCapitals("fe", "fe"))
        assertFalse(matchesCapitals("ef", "fe"))
        assertFalse(matchesCapitals("fe", ""))
    }

    @Test fun `auto-open still prefers a match by name`() {
        // "gm": Gmail by name; Google Maps and Google Play Music by capitals. Gmail opens.
        assertEquals("Gmail", soleMatch(rank("gm")))
        // "fe": Feeder by name, FairEmail by capitals. Feeder opens.
        assertEquals("Feeder", soleMatch(rank("fe")))
        // "tr": Translate by name, Tiny Tiny RSS by capitals. Translate opens.
        assertEquals("Translate", soleMatch(rank("tr")))
    }

    @Test fun `a single match by capitals opens when no name matches`() {
        assertEquals("Battery Monitor", soleMatch(rank("bm")))
        assertEquals("K-9 Mail", soleMatch(rank("km")))
    }

    @Test fun `two matches by capitals open nothing`() {
        assertNull(soleMatch(rank("gm", apps - "Gmail"))) // Google Maps and Google Play Music
        assertNull(soleMatch(rank("gg")))
    }

    @Test fun `without capitals the ranking is what it was`() {
        val names = apps.map { normalize(it) }
        assertFalse("fairemail" in rankMatches(names, "fe") { it }.map { it.second })
    }
}
