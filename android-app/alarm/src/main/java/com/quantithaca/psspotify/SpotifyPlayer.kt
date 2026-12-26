package com.quantithaca.psspotify

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.types.PlayerState

/**
 * Plays songs at random from [music] through the installed Spotify app. Each time a song ends, a random entry
 * is picked again; for a playlist, a random song in it. Main thread only.
 */
class SpotifyPlayer(
    private val context: Context,
    private val music: List<Music>,
    private val onSong: (String) -> Unit,
    private val onFailed: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val playNext = Runnable { next() }
    private var remote: SpotifyAppRemote? = null
    private var last: Music? = null
    private var stopped = false

    fun start() = connect(context, showAuthView = false, object : Connector.ConnectionListener {
        override fun onConnected(connected: SpotifyAppRemote) {
            if (stopped) return SpotifyAppRemote.disconnect(connected)
            remote = connected
            // Spotify may last have played on a speaker or computer
            connected.connectApi.connectSwitchToLocalDevice()
            connected.playerApi.setRepeat(0)
            connected.playerApi.subscribeToPlayerState().setEventCallback(::onState)
            next()
        }

        // Also called when an existing connection breaks
        override fun onFailure(error: Throwable) = fail(error)
    })

    /** Plays another random song. With [restart], doesn't rely on anything playing already. */
    fun next(restart: Boolean = false) {
        handler.removeCallbacks(playNext)
        val player = remote?.playerApi ?: return
        val pick = music.pick(last) ?: return
        val alreadyIn = pick == last && !restart
        last = pick
        Log.i(TAG, "Playing ${pick.name} (${pick.uri})")
        if (pick.isPlaylist && alreadyIn) {
            player.skipNext().setErrorCallback(::fail)
            return
        }
        // Not skipToIndex with a random number: for some playlists it does nothing and reports success
        player.setShuffle(pick.isPlaylist)
        player.play(pick.uri)
            // A playlist can start with its first song even when shuffled; the one after that is random
            .setResultCallback { if (pick.isPlaylist && !stopped) player.skipNext() }
            .setErrorCallback(::fail)
    }

    private fun onState(state: PlayerState) {
        handler.removeCallbacks(playNext)
        val song = state.track ?: return
        Log.i(TAG, "Spotify: ${song.name}, paused=${state.isPaused}, at ${state.playbackPosition} of ${song.duration} ms")
        if (stopped || state.isPaused) return
        onSong(listOfNotNull(song.name, song.artist?.name).joinToString("\n"))
        // Just before the end: afterwards Spotify would go on with a song of its own choice
        val left = song.duration - state.playbackPosition - 1000
        if (song.duration > 0) handler.postDelayed(playNext, left.coerceAtLeast(0))
    }

    private fun fail(error: Throwable) {
        Log.w(TAG, "Spotify playback failed", error)
        if (!stopped) onFailed(explain(error))
    }

    fun stop() {
        if (stopped) return
        stopped = true
        handler.removeCallbacks(playNext)
        val remote = remote ?: return
        this.remote = null
        remote.playerApi.pause()
        handler.postDelayed({ SpotifyAppRemote.disconnect(remote) }, 1000) // let the pause arrive first
    }

    companion object {
        private const val TAG = "SpotifyPlayer"

        private fun connect(context: Context, showAuthView: Boolean, listener: Connector.ConnectionListener) {
            val params = ConnectionParams.Builder(BuildConfig.SPOTIFY_CLIENT_ID)
                .setRedirectUri(SpotifyApi.REDIRECT_URI)
                .showAuthView(showAuthView)
                .build()
            try {
                SpotifyAppRemote.connect(context, params, listener)
            } catch (e: RuntimeException) { // an alarm must survive whatever the library does
                listener.onFailure(e)
            }
        }

        private fun explain(error: Throwable): String {
            val advice = when (error) {
                is NotLoggedInException -> "Open the Spotify app and log in."
                is OfflineModeException -> "Turn off offline mode in the Spotify app."
                is UserNotAuthorizedException -> "Open this app, edit the alarm and tap Try alarm to allow playback."
                is AuthenticationFailedException ->
                    "In the Spotify dashboard, check the package name, SHA-1 and redirect URI."
                else -> "Open the Spotify app once, then try again."
            }
            return "Spotify didn't work. $advice\n(${error.javaClass.simpleName}: ${error.message})"
        }

        /** Asks for permission to control Spotify if it isn't given yet. [onDone] gets an error message, or null if it worked. */
        fun authorize(context: Context, onDone: (String?) -> Unit) {
            if (!SpotifyAppRemote.isSpotifyInstalled(context)) return onDone("The Spotify app is not installed.")
            var done = false
            connect(context, showAuthView = true, object : Connector.ConnectionListener {
                override fun onConnected(connected: SpotifyAppRemote) {
                    SpotifyAppRemote.disconnect(connected)
                    if (!done) onDone(null)
                    done = true
                }

                override fun onFailure(error: Throwable) {
                    Log.w(TAG, "Couldn't connect to the Spotify app", error)
                    if (!done) onDone(explain(error))
                    done = true
                }
            })
        }
    }
}
