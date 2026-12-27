package com.quantithaca.psfolders

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {
    @Test
    fun readsAlbums() {
        val page = JSONObject(
            """{"items": [null, {"added_at": "2026-01-01", "album": {"uri": "spotify:album:1", "name": "Blue",
            "total_tracks": 10, "artists": [{"name": "A"}, {"name": "B"}],
            "images": [{"url": "big", "width": 640}, {"url": "middle", "width": 300}, {"url": "small", "width": 64}]}}]}""",
        )
        assertEquals(listOf(Item("spotify:album:1", "Blue", "A, B", "middle", 10)), parseAlbums(page))
    }

    @Test
    fun readsPlaylistsWithoutContentsOrImages() {
        val page = JSONObject(
            """{"items": [{"uri": "spotify:playlist:1", "name": "Mine", "owner": {"display_name": "Me"},
            "items": {"total": 3}, "images": [{"url": "own", "width": null}]}, null,
            {"uri": "spotify:playlist:2", "name": "Other", "owner": {"display_name": null}, "images": null}]}""",
        )
        val expected = listOf(
            Item("spotify:playlist:1", "Mine", "Me", "own", 3),
            Item("spotify:playlist:2", "Other", "", null, 0),
        )
        assertEquals(expected, parsePlaylists(page))
    }

    @Test
    fun countsMissingSongsInPositions() {
        val first = JSONObject(
            """{"items": [{"item": {"name": "One", "artists": [{"name": "A"}]}}, {"item": null}, null]}""",
        )
        val second = JSONObject("""{"items": [{"track": {"name": "Four", "artists": []}}]}""")
        assertEquals(listOf(Track(0, "One", "A"), Track(3, "Four", "")), parseTracks(listOf(first, second)))
    }

    @Test
    fun readsAlbumTracks() {
        val page = JSONObject("""{"items": [{"name": "One", "artists": [{"name": "A"}]}]}""")
        assertEquals(listOf(Track(0, "One", "A")), parseTracks(listOf(page)))
    }
}
