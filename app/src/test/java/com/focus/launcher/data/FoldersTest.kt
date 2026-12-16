package com.focus.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Folders (issue 64): the pure rules behind them, and how they are stored. */
class FoldersTest {
    private val two = Settings(
        folders = listOf(
            AppFolder("1", "Work", listOf("mail/.Main", "chat/.Main")),
            AppFolder("2", "Games", listOf("chess/.Main")),
        ),
    )

    @Test fun `a new folder gets the app and a fresh id`() {
        val s = two.createFolderWith("  Reading   list ", "news/.Main")
        val made = s.folders.last()
        assertEquals("3", made.id)
        assertEquals("Reading list", made.name)
        assertEquals(listOf("news/.Main"), made.apps)
        assertEquals(made, s.folderOf("news/.Main"))
    }

    @Test fun `a new folder takes the app out of its old one`() {
        val s = two.createFolderWith("Board games", "chess/.Main")
        // "Games" lost its only app, so it is gone.
        assertNull(s.folder("2"))
        assertEquals("Board games", s.folderOf("chess/.Main")?.name)
    }

    @Test fun `a name that is already there reuses that folder, and a blank one does nothing`() {
        val s = two.createFolderWith("work", "notes/.Main")
        assertEquals(2, s.folders.size)
        assertEquals(listOf("mail/.Main", "chat/.Main", "notes/.Main"), s.folder("1")?.apps)
        assertSame(two, two.createFolderWith("   ", "notes/.Main"))
    }

    @Test fun `an app is in one folder at a time`() {
        val s = two.moveToFolder("mail/.Main", "2")
        assertEquals(listOf("chat/.Main"), s.folder("1")?.apps)
        assertEquals(listOf("chess/.Main", "mail/.Main"), s.folder("2")?.apps)
        assertEquals("2", s.folderOf("mail/.Main")?.id)
    }

    @Test fun `moving where it already is, or to no folder, changes nothing`() {
        assertSame(two, two.moveToFolder("mail/.Main", "1"))
        assertSame(two, two.moveToFolder("mail/.Main", "nope"))
    }

    @Test fun `taking the last app out removes the folder and its place on home`() {
        val pinned = two.copy(favorites = listOf("a/.A", folderHomeKey("2")))
        val s = pinned.removeFromFolder("chess/.Main")
        assertNull(s.folder("2"))
        assertEquals(listOf("a/.A"), s.favorites)
        assertNull(s.folderOf("chess/.Main"))
        // Not in a folder: nothing to do.
        assertSame(s, s.removeFromFolder("chess/.Main"))
    }

    @Test fun `taking one app out leaves the rest in order`() {
        val s = two.removeFromFolder("mail/.Main")
        assertEquals(listOf("chat/.Main"), s.folder("1")?.apps)
    }

    @Test fun `rename keeps the id and ignores a blank name`() {
        val s = two.renameFolder("1", " Office ")
        assertEquals("Office", s.folder("1")?.name)
        assertEquals(two.folder("1")?.apps, s.folder("1")?.apps)
        assertEquals("Office", s.renameFolder("1", "  ").folder("1")?.name)
    }

    @Test fun `delete gives the apps back and unpins`() {
        val pinned = two.copy(favorites = listOf(folderHomeKey("1"), "a/.A"))
        val s = pinned.deleteFolder("1")
        assertNull(s.folderOf("mail/.Main"))
        assertEquals(listOf("a/.A"), s.favorites)
        assertEquals(listOf("2"), s.folders.map { it.id })
    }

    @Test fun `pinning takes a fast app's place and stops when home is full`() {
        val s = two.pinFolder("1")
        assertTrue(s.isPinned("1"))
        assertEquals(listOf("folder:1"), s.favorites)
        assertSame(s, s.pinFolder("1"))
        assertSame(two, two.pinFolder("nope"))
        val full = two.copy(favorites = List(MAX_FAVORITES) { "app$it/.A" })
        assertSame(full, full.pinFolder("1"))
        assertFalse(s.unpinFolder("1").isPinned("1"))
    }

    @Test fun `only apps that are there and folders that exist take a place on home`() {
        val s = two.copy(favorites = listOf("a/.A", "gone/.G", folderHomeKey("2"), folderHomeKey("8")))
        assertEquals(listOf("a/.A", "folder:2"), s.shownFavorites { it == "a/.A" })
    }

    @Test fun `folders are listed by name`() {
        val folders = listOf(AppFolder("1", "work"), AppFolder("2", "Banking"), AppFolder("3", "Ändern"), AppFolder("4", "art"))
        assertEquals(listOf("Ändern", "art", "Banking", "work"), folders.sortedByName().map { it.name })
    }

    @Test fun `home keys tell folders from apps`() {
        assertEquals("7", folderIdOf(folderHomeKey("7")))
        assertNull(folderIdOf("com.example/.Main"))
        assertNull(folderIdOf("com.example/.Main#10"))
    }

    @Test fun `grouping keeps the list order, leaves out empty folders and keeps the rest loose`() {
        val folders = listOf(
            AppFolder("1", "Work", listOf("mail", "chat")),
            AppFolder("2", "Games", listOf("chess")),
            AppFolder("3", "Empty here", listOf("not-in-this-tab")),
        )
        val g = groupIntoFolders(listOf("chat", "clock", "mail", "maps"), folders) { it }
        assertEquals(listOf("Work"), g.folders.map { it.first.name })
        assertEquals(listOf("chat", "mail"), g.folders.single().second)
        assertEquals(listOf("clock", "maps"), g.loose)
    }

    @Test fun `no folders, nothing grouped`() {
        val g = groupIntoFolders(listOf("a", "b"), emptyList()) { it }
        assertTrue(g.folders.isEmpty())
        assertEquals(listOf("a", "b"), g.loose)
    }

    @Test fun `folders survive a round trip, pinned or not`() {
        val s = two.copy(favorites = listOf("a/.A", folderHomeKey("2")))
        assertEquals(s, Settings.fromJson(s.toJson()))
        assertEquals(s, SettingsBackup.read(SettingsBackup.write(s)))
    }

    @Test fun `older settings without folders read as none`() {
        val s = Settings.fromJson(JSONObject("""{"dark":false,"favorites":["a/.A","b/.B"]}"""))
        assertTrue(s.folders.isEmpty())
        assertEquals(listOf("a/.A", "b/.B"), s.favorites)
    }

    @Test fun `damaged folder entries are dropped, not fatal`() {
        val json = JSONObject(
            """{"favorites":["folder:9","folder:1","a/.A"],"folders":[
                {"id":"1","name":"Work","apps":["mail","chat"]},
                {"id":"1","name":"Again","apps":["x"]},
                {"name":"No id","apps":["y"]},
                {"id":"4","name":"  ","apps":["z"]},
                {"id":"5","name":"Shares","apps":["mail","maps"]},
                {"id":"6","name":"Nothing left","apps":["chat"]},
                "not an object"
            ]}""",
        )
        val s = Settings.fromJson(json)
        assertEquals(listOf("1", "5"), s.folders.map { it.id })
        assertEquals(listOf("mail", "chat"), s.folder("1")?.apps)
        // mail was already in Work; Shares keeps what is its own.
        assertEquals(listOf("maps"), s.folder("5")?.apps)
        // The pin of a folder that is not there is dropped.
        assertEquals(listOf("folder:1", "a/.A"), s.favorites)
    }
}
