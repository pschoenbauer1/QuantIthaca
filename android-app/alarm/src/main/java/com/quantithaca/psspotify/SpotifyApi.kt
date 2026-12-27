package com.quantithaca.psspotify

import android.content.Context
import android.net.Uri
import com.quantithaca.spotify.SpotifyClient
import com.quantithaca.spotify.form
import com.quantithaca.spotify.objects
import java.text.Collator
import org.json.JSONObject

/** Spotify's Web API, for finding music. */
object SpotifyApi {
    const val REDIRECT_URI = "quantithaca-ps-spotify://callback"
    // app-remote-control is for SpotifyPlayer; the others are for finding music
    private const val SCOPE = "app-remote-control playlist-read-private playlist-read-collaborative user-read-recently-played"

    private val client = SpotifyClient(BuildConfig.SPOTIFY_CLIENT_ID, REDIRECT_URI, SCOPE)

    val configured get() = client.configured
    fun signedIn(context: Context): Boolean = client.signedIn(context)
    fun signIn(context: Context) = client.signIn(context)
    fun finishSignIn(context: Context, uri: Uri): Boolean = client.finishSignIn(context, uri)
    fun signOut(context: Context) = client.signOut(context)

    /** Playlists or songs matching [text], best match first. Blocking. */
    fun search(context: Context, text: String, playlists: Boolean): List<Music> {
        val query = form("q" to text, "type" to if (playlists) "playlist" else "track", "limit" to "10")
        return parseSearch(client.get(context, "https://api.spotify.com/v1/search?$query"))
    }

    /** What the user played last in any Spotify app; Spotify only tells the last 50 songs. Blocking. */
    fun recentlyPlayed(context: Context): Recent =
        parseRecent(client.get(context, "https://api.spotify.com/v1/me/player/recently-played?limit=50"))

    /** All playlists in the user's library. Blocking. */
    fun myPlaylists(context: Context): List<Music> =
        client.pages(context, "https://api.spotify.com/v1/me/playlists?limit=50").flatMap(::parsePlaylists)
}

fun parseSearch(json: JSONObject): List<Music> {
    val songs = json.optJSONObject("tracks").objects("items").map(::parseSong)
    return songs + (json.optJSONObject("playlists")?.let(::parsePlaylists) ?: emptyList())
}

private fun parseSong(song: JSONObject): Music {
    val artists = song.objects("artists").joinToString(", ") { it.getString("name") }
    return Music(song.getString("uri"), song.getString("name"), artists)
}

/** Recently played songs, and the playlists they were played from, each with the latest first. */
data class Recent(val songs: List<Music> = emptyList(), val playlistUris: List<String> = emptyList()) {
    /** [list] with recently played entries first, and otherwise in the order it has. */
    fun sort(list: List<Music>): List<Music> {
        val rank = (songs.map { it.uri } + playlistUris).withIndex().associate { it.value to it.index }
        return list.sortedBy { rank[it.uri] ?: Int.MAX_VALUE }
    }
}

fun parseRecent(json: JSONObject): Recent {
    val played = json.objects("items")
    return Recent(
        songs = played.mapNotNull { it.optJSONObject("track") }.map(::parseSong).distinctBy { it.uri },
        playlistUris = played.mapNotNull { it.optJSONObject("context") }
            .filter { it.optString("type") == "playlist" }.map { it.getString("uri") }.distinct(),
    )
}

/** By name, with accented letters next to the plain ones. */
fun sortByName(list: List<Music>): List<Music> {
    val collator = Collator.getInstance()
    return list.sortedWith { a, b -> collator.compare(a.name, b.name) }
}

fun parsePlaylists(page: JSONObject): List<Music> = page.objects("items").map { playlist ->
    // "tracks" was renamed to "items" in February 2026
    val contents = playlist.optJSONObject("items") ?: playlist.optJSONObject("tracks")
    val owner = playlist.optJSONObject("owner")?.takeUnless { it.isNull("display_name") }?.getString("display_name")
    val detail = listOfNotNull("Playlist", owner).joinToString(" · ")
    Music(playlist.getString("uri"), playlist.getString("name"), detail, contents?.optInt("total") ?: 0)
}
