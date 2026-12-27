package com.quantithaca.psfolders

import android.content.Context
import com.quantithaca.spotify.SpotifyClient
import com.quantithaca.spotify.objects
import org.json.JSONObject

/** An album or playlist in the user's Spotify library. [by] is the artist or the playlist's owner. */
data class Item(val uri: String, val name: String, val by: String, val cover: String?, val songs: Int) {
    val isAlbum get() = uri.startsWith("spotify:album:")
    val id get() = uri.substringAfterLast(':')
    val link get() = "https://open.spotify.com/${if (isAlbum) "album" else "playlist"}/$id"
}

/** [position] counts from 0 and includes songs that are no longer available, as Spotify's own count does. */
data class Track(val position: Int, val name: String, val by: String)

object Library {
    const val REDIRECT_URI = "quantithaca-ps-folders://callback"
    private const val SCOPE = "app-remote-control user-library-read playlist-read-private " +
        "playlist-read-collaborative user-modify-playback-state"
    private const val API = "https://api.spotify.com/v1"

    val client = SpotifyClient(BuildConfig.SPOTIFY_CLIENT_ID, REDIRECT_URI, SCOPE)

    /** All saved albums and playlists. Fails as a whole if any part can't be loaded. Blocking. */
    fun load(context: Context): List<Item> {
        val albums = client.pages(context, "$API/me/albums?limit=50").flatMap(::parseAlbums)
        val playlists = client.pages(context, "$API/me/playlists?limit=50").flatMap(::parsePlaylists)
        return (albums + playlists).distinctBy { it.uri }
    }

    /** Spotify refuses this with status 403 or 404 for playlists of other people. Blocking. */
    fun tracks(context: Context, item: Item): List<Track> {
        val url = if (item.isAlbum) "$API/albums/${item.id}/tracks?limit=50" else "$API/playlists/${item.id}/items?limit=50"
        return parseTracks(client.pages(context, url))
    }

    /** On the active device; status 404 if there is none. Blocking. */
    fun setShuffle(context: Context, on: Boolean) =
        client.put(context, "$API/me/player/shuffle?state=$on", JSONObject())

    /**
     * Plays [item] on the active device, which may be a speaker or computer, starting with the track at [position].
     * Status 404 if there is none. Blocking.
     */
    fun play(context: Context, item: Item, position: Int?) {
        val body = JSONObject().put("context_uri", item.uri)
        if (position != null) body.put("offset", JSONObject().put("position", position))
        client.put(context, "$API/me/player/play", body)
    }
}

fun parseAlbums(page: JSONObject): List<Item> = page.objects("items").mapNotNull { it.optJSONObject("album") }.map {
    Item(it.getString("uri"), it.getString("name"), artists(it), cover(it), it.optInt("total_tracks"))
}

fun parsePlaylists(page: JSONObject): List<Item> = page.objects("items").map {
    // "tracks" was renamed to "items" in February 2026
    val contents = it.optJSONObject("items") ?: it.optJSONObject("tracks")
    Item(it.getString("uri"), it.getString("name"), text(it.optJSONObject("owner"), "display_name"), cover(it), contents?.optInt("total") ?: 0)
}

fun parseTracks(pages: List<JSONObject>): List<Track> {
    val tracks = mutableListOf<Track>()
    var position = 0
    for (page in pages) {
        val entries = page.optJSONArray("items") ?: continue
        for (i in 0 until entries.length()) {
            val entry = entries.optJSONObject(i)
            // Playlists wrap each song in an entry that also says when it was added; albums don't
            val song = entry?.optJSONObject("item") ?: entry?.optJSONObject("track") ?: entry?.takeIf { it.has("name") }
            if (song != null) tracks += Track(position, song.getString("name"), artists(song))
            position++
        }
    }
    return tracks
}

private fun artists(json: JSONObject) = json.objects("artists").joinToString(", ") { text(it, "name") }

/** Android's optString turns null into the text "null". */
private fun text(json: JSONObject?, name: String): String =
    if (json == null || json.isNull(name)) "" else json.getString(name)

/** Spotify lists the largest image first; the smallest of at least 150 pixels is enough for a list. */
private fun cover(json: JSONObject): String? {
    val images = json.objects("images")
    val best = images.lastOrNull { it.optInt("width") >= 150 } ?: images.firstOrNull()
    return best?.getString("url")
}
