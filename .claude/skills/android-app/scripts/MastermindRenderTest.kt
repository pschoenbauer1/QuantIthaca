package com.quantithaca.psmastermind

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Copied into a throwaway project by render.sh. Plays a lost and a won game by taps. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
class MastermindRenderTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private lateinit var activity: MainActivity
    private val model get() = activity.model

    private fun screenshot(name: String) {
        rule.waitForIdle()
        rule.runOnUiThread {
            val view = activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(System.getProperty("out"), "$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performClick()
    private fun peg(name: String) = rule.onNodeWithContentDescription(name).performClick()
    private fun enter(vararg names: String) { names.forEach(::peg); tap("Guess") }

    private fun start(secret: List<Peg>) {
        rule.runOnUiThread { model.play(Game(secret)) }
        rule.waitForIdle()
    }

    private val secret = listOf(Peg.RED, Peg.RED, Peg.GREEN, Peg.BLUE)

    @Test
    fun screens() {
        ActivityScenario.launch(MainActivity::class.java).onActivity { activity = it }.use { scenario ->
            start(secret)
            screenshot("1-start")
            peg("Red"); peg("Green"); peg("Red")
            rule.onNodeWithText("Guess").assertIsNotEnabled()
            peg("Row 1, hole 2: Green"); peg("Row 1, hole 2: Green") // select, then empty
            assertEquals(listOf(Peg.RED, null, Peg.RED, null), model.game.current)
            peg("Green"); peg("Orange")
            rule.onNodeWithText("Guess").assertIsEnabled()
            tap("Guess")
            rule.onNodeWithContentDescription("1 black, 2 white").assertExists()
            enter("Green", "Blue", "Red", "Red")
            enter("Red", "Red", "Yellow", "Purple")
            peg("Row 4, hole 3: empty"); peg("Blue"); peg("Row 4, hole 2: empty")
            assertEquals(listOf(null, null, Peg.BLUE, null), model.game.current)
            screenshot("2-playing")
            peg("Row 4, hole 1: empty") // the selection itself isn't stored

            tap("New game"); tap("Cancel")
            assertEquals(3, model.game.guesses.size)
            val before = model.game
            scenario.recreate()
            scenario.onActivity { activity = it }
            assertEquals(before, model.game)
            assertEquals(before, Model(model.getApplication()).game) // as after closing the app
            tap("New game"); tap("Start over")
            assertTrue(model.game.guesses.isEmpty() && !model.duplicates)
            tap("New game (duplicate colors)")
            assertTrue(model.duplicates)

            start(secret)
            enter("Red", "Red", "Green", "Blue")
            rule.onNodeWithText("Cracked it in 1 guess!").assertExists()
            screenshot("3-won")
            tap("Play again")
            start(secret)
            repeat(MAX_GUESSES) { enter("Yellow", "Red", "Purple", "Orange") }
            rule.onNodeWithText("Out of guesses. The code was:").assertExists()
            screenshot("4-lost")
        }
    }

    @Test
    fun landscape() {
        RuntimeEnvironment.setQualifiers("w740dp-h360dp-land-xhdpi")
        ActivityScenario.launch(MainActivity::class.java).onActivity { activity = it }.use {
            start(secret)
            enter("Red", "Green", "Red", "Orange")
            peg("Blue")
            screenshot("5-landscape")
        }
    }
}
