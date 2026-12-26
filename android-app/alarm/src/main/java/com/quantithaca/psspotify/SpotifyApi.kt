package com.quantithaca.psspotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Collator
import org.json.JSONObject

/** The user has to sign in to Spotify (again). */
class SignInNeeded : IOException("Please sign in to Spotify.")

/** Spotify's Web API, for finding music. Signs in with PKCE, so there is no client secret in the app. */
object SpotifyApi {
    const val REDIRECT_URI = "quantithaca-ps-spotify://callback"
    // app-remote-control is for SpotifyPlayer; the others are for finding music
    private const val SCOPE = "app-remote-control playlist-read-private playlist-read-collaborative user-read-recently-played"
    private const val TOKEN_URL = "https://accounts.spotify.com/api/token"

    val configured get() = BuildConfig.SPOTIFY_CLIENT_ID.isNotEmpty()

    /** Changes whenever the user signs in or out, so that screens notice. */
    private var changes by mutableStateOf(0)

    private fun prefs(context: Context) = context.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    /** False also if the sign-in was for fewer permissions than the app needs now. */
    fun signedIn(context: Context): Boolean =
        changes >= 0 && prefs(context).contains("refresh") && prefs(context).getString("scope", null) == SCOPE

    fun signOut(context: Context) {
        prefs(context).edit().clear().apply()
        changes++
    }

    private fun randomText(): String = encode(ByteArray(48).also { SecureRandom().nextBytes(it) })

    private fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    /** Opens Spotify's sign-in page, which returns to [REDIRECT_URI]. */
    fun signIn(context: Context) {
        val verifier = randomText()
        val state = randomText()
        prefs(context).edit().putString("verifier", verifier).putString("state", state).apply()
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val query = form(
            "client_id" to BuildConfig.SPOTIFY_CLIENT_ID,
            "response_type" to "code",
            "redirect_uri" to REDIRECT_URI,
            "scope" to SCOPE,
            "state" to state,
            "code_challenge_method" to "S256",
            "code_challenge" to challenge,
        )
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://accounts.spotify.com/authorize?$query")))
    }

    /** Completes the sign-in. Returns false if [uri] doesn't belong to one that is under way. Blocking. */
    fun finishSignIn(context: Context, uri: Uri): Boolean {
        val prefs = prefs(context)
        val state = prefs.getString("state", null)
        val verifier = prefs.getString("verifier", null)
        if (state == null || verifier == null || uri.getQueryParameter("state") != state) return false
        prefs.edit().remove("state").remove("verifier").apply()
        val code = uri.getQueryParameter("code")
            ?: throw IOException("Spotify sign-in failed: ${uri.getQueryParameter("error")}")
        requestToken(
            context,
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to REDIRECT_URI,
            "code_verifier" to verifier,
        )
        prefs.edit().putString("scope", SCOPE).apply()
        changes++
        return true
    }

    private fun requestToken(context: Context, vararg fields: Pair<String, String>): String {
        val (status, body) = http(TOKEN_URL, form = form("client_id" to BuildConfig.SPOTIFY_CLIENT_ID, *fields))
        if (status == 400 && "invalid_grant" in body) { // expired after 6 months, or revoked
            signOut(context)
            throw SignInNeeded()
        }
        if (status != 200) throw IOException("Spotify sign-in failed ($status).")
        val json = JSONObject(body)
        val token = json.getString("access_token")
        val edit = prefs(context).edit()
            .putString("access", token)
            .putLong("expires", System.currentTimeMillis() + (json.getLong("expires_in") - 60) * 1000)
        // Only sometimes included; if so, the old one stops working
        json.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { edit.putString("refresh", it) }
        edit.commit()
        return token
    }

    @Synchronized // two refreshes at once would use up the same refresh token
    private fun token(context: Context, rejected: String? = null): String {
        val prefs = prefs(context)
        val current = prefs.getString("access", null)
        if (current != null && current != rejected && System.currentTimeMillis() < prefs.getLong("expires", 0)) {
            return current
        }
        val refresh = prefs.getString("refresh", null) ?: throw SignInNeeded()
        return requestToken(context, "grant_type" to "refresh_token", "refresh_token" to refresh)
    }

    private fun get(context: Context, url: String): JSONObject {
        val token = token(context)
        var (status, body) = http(url, token)
        if (status == 401) {
            val retry = http(url, token(context, rejected = token))
            status = retry.first
            body = retry.second
        }
        return when (status) {
            200 -> JSONObject(body)
            401 -> throw SignInNeeded()
            429 -> throw IOException("Too many requests to Spotify. Try again later.")
            else -> throw IOException("Spotify replied with error $status.")
        }
    }

    private fun http(url: String, token: String? = null, form: String? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (form != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(form.toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return status to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    private fun form(vararg fields: Pair<String, String>): String =
        fields.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }

    /** Playlists or songs matching [text], best match first. Blocking. */
    fun search(context: Context, text: String, playlists: Boolean): List<Music> {
        val query = form("q" to text, "type" to if (playlists) "playlist" else "track", "limit" to "10")
        return parseSearch(get(context, "https://api.spotify.com/v1/search?$query"))
    }

    /** What the user played last in any Spotify app; Spotify only tells the last 50 songs. Blocking. */
    fun recentlyPlayed(context: Context): Recent =
        parseRecent(get(context, "https://api.spotify.com/v1/me/player/recently-played?limit=50"))

    /** All playlists in the user's library. Blocking. */
    fun myPlaylists(context: Context): List<Music> {
        val playlists = mutableListOf<Music>()
        var url: String? = "https://api.spotify.com/v1/me/playlists?limit=50"
        while (url != null) {
            val page = get(context, url)
            playlists += parsePlaylists(page)
            url = if (page.isNull("next")) null else page.getString("next")
        }
        return playlists
    }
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

/** The objects in an array; Spotify's lists can contain null for items that are gone. */
private fun JSONObject?.objects(name: String): List<JSONObject> {
    val array = this?.optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}
