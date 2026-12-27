package com.quantithaca.spotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONObject

/** The user has to sign in to Spotify (again). */
class SignInNeeded : IOException("Please sign in to Spotify.")

/** Spotify answered with an error. */
class SpotifyError(val status: Int) : IOException("Spotify replied with error $status.")

private const val TOKEN_URL = "https://accounts.spotify.com/api/token"

/**
 * Spotify's Web API. Signs in with PKCE, so there is no client secret in the app. Create only one per app: it
 * makes sure that a refresh token isn't used twice.
 */
class SpotifyClient(val clientId: String, private val redirectUri: String, private val scope: String) {
    val configured get() = clientId.isNotEmpty()

    /** Changes whenever the user signs in or out, so that screens notice. */
    private var changes by mutableStateOf(0)

    private fun prefs(context: Context) = context.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    /** False also if the sign-in was for fewer permissions than the app needs now. */
    fun signedIn(context: Context): Boolean =
        changes >= 0 && prefs(context).contains("refresh") && prefs(context).getString("scope", null) == scope

    fun signOut(context: Context) {
        prefs(context).edit().clear().apply()
        changes++
    }

    private fun randomText(): String = encode(ByteArray(48).also { SecureRandom().nextBytes(it) })

    private fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    /** Opens Spotify's sign-in page, which returns to [redirectUri]. */
    fun signIn(context: Context) {
        val verifier = randomText()
        val state = randomText()
        prefs(context).edit().putString("verifier", verifier).putString("state", state).apply()
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val query = form(
            "client_id" to clientId,
            "response_type" to "code",
            "redirect_uri" to redirectUri,
            "scope" to scope,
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
            "redirect_uri" to redirectUri,
            "code_verifier" to verifier,
        )
        prefs.edit().putString("scope", scope).apply()
        changes++
        return true
    }

    private fun requestToken(context: Context, vararg fields: Pair<String, String>): String {
        val (status, body) = http(TOKEN_URL, form = form("client_id" to clientId, *fields))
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

    /** Blocking. */
    fun get(context: Context, url: String): JSONObject = JSONObject(request(context, url))

    /** All pages of a list, starting at [url]. Blocking. */
    fun pages(context: Context, url: String): List<JSONObject> {
        val pages = mutableListOf<JSONObject>()
        var next: String? = url
        while (next != null) {
            val page = get(context, next)
            pages += page
            next = if (page.isNull("next")) null else page.getString("next")
        }
        return pages
    }

    /** Blocking. */
    fun put(context: Context, url: String, json: JSONObject) {
        request(context, url, json)
    }

    private fun request(context: Context, url: String, put: JSONObject? = null): String {
        val token = token(context)
        var (status, body) = http(url, token, put = put)
        if (status == 401) {
            val retry = http(url, token(context, rejected = token), put = put)
            status = retry.first
            body = retry.second
        }
        return when (status) {
            in 200..299 -> body
            401 -> throw SignInNeeded()
            429 -> throw IOException("Too many requests to Spotify. Try again later.")
            else -> {
                Log.w("SpotifyClient", "Error $status: $body")
                throw SpotifyError(status)
            }
        }
    }

    private fun http(url: String, token: String? = null, form: String? = null, put: JSONObject? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (form != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(form.toByteArray()) }
            }
            if (put != null) {
                connection.requestMethod = "PUT"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(put.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return status to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: UnknownHostException) {
            throw IOException("No internet connection.", e)
        } finally {
            connection.disconnect()
        }
    }
}

fun form(vararg fields: Pair<String, String>): String =
    fields.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }

/** The objects in an array; Spotify's lists can contain null for items that are gone. */
fun JSONObject?.objects(name: String): List<JSONObject> {
    val array = this?.optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}
