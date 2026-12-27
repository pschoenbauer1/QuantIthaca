package com.quantithaca.psfolders

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldersTest {
    private val album = Item("spotify:album:a", "Été", "Zaz", null, 5)
    private val playlist = Item("spotify:playlist:p", "Dinner", "Me", null, 9)
    private val library = listOf(album, playlist)

    // Jazz (1) > Live (2) > Trio (3), and Rock (4)
    private val tree = Folders(listOf(Folder(1, "Jazz"), Folder(2, "Live", 1), Folder(3, "Trio", 2), Folder(4, "Rock")))

    private fun Folders.show(id: Int = TOP, query: String = "", kind: Kind = Kind.ALL, byArtist: Boolean = false) =
        list(library, this, id, query, kind, byArtist)

    @Test
    fun createsAndRenames() {
        val (folders, id) = tree.create(" Bebop ", 1)
        assertEquals(Folder(5, "Bebop", 1), folders.find(id))
        assertEquals("Jazz › Hard bop", folders.rename(id, "Hard bop").pathText(id))
    }

    @Test
    fun movesAlbumsPlaylistsAndFoldersTogether() {
        val moved = tree.move(setOf(4), setOf(album.uri, playlist.uri), 2)
        assertEquals(listOf(playlist, album), moved.show(2).items)
        assertEquals(listOf("Rock", "Trio"), moved.show(2).folders.map { it.name })
        assertTrue(moved.show().items.isEmpty())
        assertEquals(listOf(2), moved.recent)
        val out = moved.move(emptySet(), setOf(album.uri), TOP)
        assertEquals(listOf(album), out.show().items)
        assertEquals(listOf(playlist), out.show(2).items)
    }

    @Test
    fun neverPutsFolderInsideItself() {
        assertFalse(tree.canMove(setOf(1), 1))
        assertFalse(tree.canMove(setOf(1), 3))
        assertTrue(tree.canMove(setOf(3), 1))
        assertThrows(IllegalArgumentException::class.java) { tree.move(setOf(1), emptySet(), 3) }
        assertEquals(listOf("Rock" to 0), targets(tree, setOf(1)).map { it.first.name to it.second })
        assertEquals(listOf(0, 1, 2, 0), targets(tree, emptySet()).map { it.second })
    }

    @Test
    fun deletingKeepsContents() {
        val filled = tree.move(emptySet(), setOf(album.uri), 2).move(emptySet(), setOf(playlist.uri), 4)
        val deleted = filled.delete(2).delete(4)
        assertEquals(1, deleted.folderOf(album.uri))
        assertEquals(1, deleted.find(3)?.parent)
        assertEquals(TOP, deleted.folderOf(playlist.uri))
        assertTrue(deleted.recent.isEmpty())
    }

    @Test
    fun searchesEverywhereWithoutAccents() {
        val filed = tree.move(emptySet(), setOf(album.uri), 3)
        assertEquals(listOf(album), filed.show(4, "ete zaz").items)
        assertEquals(listOf("Live"), filed.show(4, "LIV").folders.map { it.name })
        assertEquals(listOf(playlist), filed.show(TOP, "e", Kind.PLAYLISTS).items)
        assertEquals(listOf(playlist, album), tree.show(byArtist = true).items)
    }

    @Test
    fun survivesExportAndImport() {
        val filed = tree.move(emptySet(), setOf(album.uri, "spotify:album:gone"), 3)
        assertEquals(filed, Folders.fromJson(JSONObject(filed.toJson().toString(2))))
        assertEquals(album, itemFromJson(JSONObject(album.toJson().toString())))
    }

    @Test
    fun keepsPictures() {
        val changed = tree.setPicture(2, "ab-1.webp").rename(2, "Concerts").move(setOf(2), emptySet(), 4)
        assertEquals("ab-1.webp", changed.find(2)?.picture)
        assertEquals(changed, Folders.fromJson(JSONObject(changed.toJson().toString())))
        // An imported file must not be able to point elsewhere
        val outside = tree.setPicture(2, "../folders.json")
        assertEquals(null, Folders.fromJson(outside.toJson()).find(2)?.picture)
    }

    @Test
    fun refusesBrokenFiles() {
        val cycle = """{"folders": [{"id": 1, "name": "A", "parent": 2}, {"id": 2, "name": "B", "parent": 1}], "places": {}}"""
        val orphan = """{"folders": [{"id": 1, "name": "A", "parent": 9}], "places": {}}"""
        for (text in listOf(cycle, orphan, "{}")) {
            assertThrows(JSONException::class.java) { Folders.fromJson(JSONObject(text)) }
        }
    }
}
