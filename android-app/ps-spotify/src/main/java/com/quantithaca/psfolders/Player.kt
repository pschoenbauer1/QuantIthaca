package com.quantithaca.psfolders

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.quantithaca.spotify.SpotifyError
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.PlayerState
import java.io.IOException
import java.net.UnknownHostException
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class Control { PREVIOUS, NEXT, PAUSE, RESUME, SHUFFLE }

/** What came of asking Spotify's servers to play. */
enum class Online { PLAYING, NO_DEVICE, NO_INTERNET, FAILED }

/** Without internet, Spotify may refuse to be controlled by other apps, even for downloaded music. */
class RefusedOffline(cause: Throwable) : IOException("Spotify can't be controlled without internet.", cause)

/** Failures are not final: the Spotify app itself may still be able to play. */
suspend fun tryOnline(request: () -> Unit): Online = try {
    withContext(Dispatchers.IO) { request() }
    Online.PLAYING
} catch (e: IOException) {
    when {
        e is SpotifyError && e.status == 404 -> Online.NO_DEVICE
        // Coroutines can wrap an exception in a copy of itself
        generateSequence<Throwable>(e) { it.cause }.any { it is UnknownHostException } -> Online.NO_INTERNET
        else -> Online.FAILED
    }
}

private const val NO_ANSWER = "The Spotify app didn't answer. Open it once, then try again."

private fun describe(error: Throwable) = "Spotify app: ${error.javaClass.simpleName}: ${error.message}"

/**
 * Waits for the answer without blocking the thread. Not called await, because Spotify's class has a function of that
 * name, which would be used instead: it blocks the main thread, on which the answer arrives, and so waits forever.
 */
suspend fun <T : Any> CallResult<T>.result(): T = withTimeoutOrNull(10_000) {
    suspendCancellableCoroutine { waiting ->
        setResultCallback { if (waiting.isActive) waiting.resume(it) }
        setErrorCallback { if (waiting.isActive) waiting.resumeWithException(IOException(describe(it), it)) }
    }
} ?: throw IOException(NO_ANSWER)

/** SHA-1 of the key this installation is signed with, as Spotify's dashboard wants it. */
fun fingerprint(context: Context): String {
    val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    val key = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return "SHA-1 unknown"
    return MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString(":") { "%02X".format(it) }
}

/** Controls the installed Spotify app, which does the actual playing. Main thread only. */
class Player(private val context: Context) {
    private val scope = MainScope()
    private val connecting = Mutex()
    private var remote: SpotifyAppRemote? = null

    /** What Spotify is playing; null while not connected. */
    var state by mutableStateOf<PlayerState?>(null)
        private set

    /** Finds out what is playing, unless the user hasn't given permission yet or Spotify doesn't answer. */
    fun connectQuietly() {
        scope.launch {
            try {
                connect(askPermission = false)
            } catch (e: IOException) {
                Log.i(TAG, "Not connected: ${e.message}")
            }
        }
    }

    /** Connects unless already connected. May show Spotify's permission page if [askPermission]. */
    private suspend fun connect(
        askPermission: Boolean,
        // Longer if the user may have to answer Spotify's question first
        timeout: Long = if (askPermission) 60_000 else 10_000,
    ): SpotifyAppRemote = connecting.withLock {
        remote?.takeIf { it.isConnected }?.let { return@withLock it }
        if (!SpotifyAppRemote.isSpotifyInstalled(context)) throw IOException("The Spotify app is not installed.")
        val connected = withTimeoutOrNull(timeout) { open(askPermission) }
            ?: throw IOException(NO_ANSWER)
        remote = connected
        connected.playerApi.subscribeToPlayerState().setEventCallback { if (remote === connected) state = it }
        connected
    }

    private suspend fun open(askPermission: Boolean): SpotifyAppRemote = suspendCancellableCoroutine { waiting ->
        val params = ConnectionParams.Builder(Library.client.clientId)
            .setRedirectUri(Library.REDIRECT_URI)
            .showAuthView(askPermission)
            .build()
        SpotifyAppRemote.connect(context, params, object : Connector.ConnectionListener {
            private var mine: SpotifyAppRemote? = null

            override fun onConnected(connected: SpotifyAppRemote) {
                mine = connected
                if (waiting.isActive) waiting.resume(connected) else SpotifyAppRemote.disconnect(connected)
            }

            // Also called when an existing connection breaks
            override fun onFailure(error: Throwable) {
                Log.w(TAG, "No connection to the Spotify app", error)
                if (waiting.isActive) waiting.fail(error) else if (mine != null && remote === mine) disconnect()
            }
        })
    }

    fun disconnect() {
        remote?.let(SpotifyAppRemote::disconnect)
        remote = null
        state = null
    }

    suspend fun control(action: Control) {
        val player = connect(askPermission = true).playerApi
        when (action) {
            Control.PREVIOUS -> player.skipPrevious()
            Control.NEXT -> player.skipNext()
            Control.PAUSE -> player.pause()
            Control.RESUME -> player.resume()
            Control.SHUFFLE -> player.toggleShuffle()
        }.result()
    }

    /** Plays all of [item], in order or shuffled, on the device Spotify is using. */
    suspend fun play(item: Item, shuffle: Boolean) {
        // Shuffling only affects what follows, so the first song has to be picked here
        val start = if (shuffle && item.songs > 0) Random.nextInt(item.songs) else null
        val result = tryOnline {
            Library.setShuffle(context, shuffle)
            Library.play(context, item, start)
        }
        if (result == Online.PLAYING) return
        explainingRefusal(result) {
            val player = remoteAfter(result).playerApi
            player.setShuffle(shuffle).result()
            player.play(item.uri).result()
            // It can start with the first song even when shuffled; the one after that is random
            if (shuffle) player.skipNext().result()
        }
    }

    /** Plays [item] from the track at [position], on the device Spotify is using. */
    suspend fun playFrom(item: Item, position: Int) {
        var result = tryOnline { Library.play(context, item, position) }
        if (result == Online.PLAYING) return
        if (result == Online.NO_INTERNET) {
            return explainingRefusal(result) { skipTo(remoteAfter(result), item, position) }
        }
        val remote = remoteAfter(result)
        // Spotify's servers can take a moment to notice that this phone has become the active device
        for (wait in listOf(0L, 700L, 1500L)) {
            if (result != Online.NO_DEVICE) break
            delay(wait)
            result = tryOnline { Library.play(context, item, position) }
            if (result == Online.PLAYING) return
        }
        skipTo(remote, item, position)
    }

    /** The last resort: for some playlists it does nothing and reports success (spotify/android-sdk issue 339). */
    private suspend fun skipTo(remote: SpotifyAppRemote, item: Item, position: Int) {
        Log.w(TAG, "Falling back to skipToIndex")
        remote.playerApi.skipToIndex(item.uri, position).result()
    }

    private suspend fun explainingRefusal(result: Online, action: suspend () -> Unit) = try {
        action()
    } catch (e: IOException) {
        if (result == Online.NO_INTERNET) throw RefusedOffline(e) else throw e
    }

    /** The Spotify app, which becomes the active device only if there is no other: playback must not move by itself. */
    private suspend fun remoteAfter(result: Online): SpotifyAppRemote {
        // Spotify can't ask for permission without internet
        if (result == Online.NO_INTERNET) return connect(askPermission = false, timeout = 5_000)
        val remote = connect(askPermission = true)
        if (result != Online.NO_DEVICE) return remote
        try {
            withTimeoutOrNull(3000) { remote.connectApi.connectSwitchToLocalDevice().result() }
                ?: Log.w(TAG, "No answer about switching to this phone")
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't switch to this phone", e)
        }
        return remote
    }

    private fun CancellableContinuation<*>.fail(error: Throwable) {
        // Spotify reports the first of these also when the dashboard doesn't match (spotify/android-sdk issue 384)
        val setup = error is UserNotAuthorizedException || error is AuthenticationFailedException
        val text = if (setup) {
            "Spotify didn't let this app play. At developer.spotify.com/dashboard, this app's Android package must be:\n" +
                "${this@Player.context.packageName}\n${fingerprint(this@Player.context)}\n(${error.javaClass.simpleName})"
        } else {
            describe(error)
        }
        resumeWithException(IOException(text, error))
    }

    private companion object {
        const val TAG = "Player"
    }
}
