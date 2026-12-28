package com.quantithaca.psmastermind

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

/** The current game, stored after every change so that it survives closing the app. */
class Model(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("mastermind", Context.MODE_PRIVATE)

    /** Whether the current secret may contain a colour more than once. */
    var duplicates by mutableStateOf(prefs.getBoolean("duplicates", true))
        private set

    var game by mutableStateOf(prefs.getString("game", null)?.let(Game::decode) ?: Game.start(duplicates))
        private set

    init {
        play(game)
    }

    fun play(next: Game) {
        game = next
        prefs.edit().putString("game", next.encode()).apply()
    }

    fun newGame(duplicates: Boolean) {
        this.duplicates = duplicates
        prefs.edit().putBoolean("duplicates", duplicates).apply()
        play(Game.start(duplicates))
    }
}
