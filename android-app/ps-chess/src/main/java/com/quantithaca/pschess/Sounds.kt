package com.quantithaca.pschess

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.staticCompositionLocalOf

/** Called by the board when a piece has moved; true for a capture. */
val LocalMoveSound = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** The knock of a piece on the board, at the phone's media volume. */
class Sounds(context: Context) {
    val pool: SoundPool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val move = pool.load(context, R.raw.move, 1)
    private val capture = pool.load(context, R.raw.capture, 1)

    fun play(captures: Boolean) {
        pool.play(if (captures) capture else move, 1f, 1f, 1, 0, 1f)
    }
}
