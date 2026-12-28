package com.quantithaca.pschess

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import java.io.File
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Copied into a throwaway project by render.sh. Plays on the board with taps and drags. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
class ChessRenderTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private lateinit var activity: MainActivity
    private val model get() = activity.model

    /** Lets [millis] of the app's own delays pass, and returns work from background threads. */
    private fun pass(millis: Long = 0) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        rule.waitForIdle()
    }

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
    private fun board() = rule.onNodeWithContentDescription("Chess board")

    private fun pressBack() {
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun onBoard(move: String, white: Boolean, drag: Boolean) = board().performTouchInput {
        val cell = width / 8f
        fun middle(square: Int): Offset {
            val x = if (white) square % 8 else 7 - square % 8
            val y = if (white) 7 - square / 8 else square / 8
            return Offset((x + 0.5f) * cell, (y + 0.5f) * cell)
        }
        val from = middle(origin(move))
        val to = middle(target(move))
        down(from)
        if (drag) for (i in 1..5) moveTo(from + (to - from) * (i / 5f)) else { up(); down(to) }
        up()
    }

    @Test
    fun screens() {
        ActivityScenario.launch(MainActivity::class.java).onActivity { activity = it }.use {
            rule.waitUntil(10_000) { pass(); model.book != null }
            sounds()
            explores()
            System.getenv("STOCKFISH")?.let { usesEngine(File(it)) }
            trains()
            endgames()
        }
    }

    private fun sounds() {
        val pool = shadowOf(activity.sounds.pool)
        fun played(sound: Int) = pool.wasResourcePlayed(sound).also { pool.clearPlayed() }
        fun play(move: String) {
            onBoard(move, white = true, drag = move != "d7d5")
            pass(200)
        }
        play("e2e4")
        assertTrue(played(R.raw.move))
        play("d7d5")
        assertTrue(played(R.raw.move))
        play("e4d5")
        assertTrue(played(R.raw.capture))
        pressBack() // taking back is silent
        pass(200)
        assertFalse(played(R.raw.move) || played(R.raw.capture))
        rule.onNodeWithContentDescription("Turn sound off").performClick()
        play("e4d5")
        assertFalse(played(R.raw.capture))
        screenshot("chess-sound-off")
        rule.onNodeWithContentDescription("Turn sound on").performClick()
        rule.runOnUiThread { model.explore(emptyList(), true) }
    }

    private fun explores() {
        screenshot("chess-start")
        board().performTouchInput { // hold the g1 knight above the board's middle
            down(Offset(width * 6.5f / 8, width * 7.5f / 8))
            moveTo(Offset(width * 5f / 8, width * 5f / 8))
            moveTo(Offset(width / 2f, width / 2f))
        }
        screenshot("chess-holding")
        board().performTouchInput { up() }
        assertTrue(model.moves.isEmpty())
        onBoard("e2e4", white = true, drag = true)
        onBoard("c7c5", white = true, drag = false)
        assertEquals(listOf("e2e4", "c7c5"), model.moves)
        assertEquals("Sicilian Defense", model.explored.line?.name)
        screenshot("chess-sicilian")
        onBoard("a2a5", white = true, drag = true) // illegal
        assertEquals(2, model.moves.size)
        rule.onNodeWithContentDescription("Forward").performClick()
        assertEquals("g1f3", model.moves.last())
        rule.onNodeWithContentDescription("Back").performClick()
        pressBack()
        assertEquals(1, model.ply)
        pressBack()
        assertEquals(0, model.ply)
        assertFalse(activity.isFinishing)
        assertFalse(activity.onBackPressedDispatcher.hasEnabledCallbacks()) // the next one leaves the app
        rule.onNodeWithContentDescription("Forward").performClick()
        onBoard("h7h6", white = true, drag = false)
        onBoard("a1a2", white = true, drag = false) // own piece: only selects it
        onBoard("h2h4", white = true, drag = false)
        onBoard("a7a6", white = true, drag = false)
        rule.onNodeWithText("Out of book").assertExists()
        screenshot("chess-out-of-book")

        tap("Search")
        screenshot("chess-list")
        rule.onNode(hasSetTextAction()).assertIsFocused().performTextInput("najdorf")
        pass()
        screenshot("chess-search")
        tap("Sicilian Defense: Najdorf Variation")
        assertEquals(10, model.ply)
        rule.waitForIdle()
        screenshot("chess-najdorf")
        rule.onAllNodesWithText("Train")[1].performClick() // the first is the tab
        assertEquals("Sicilian Defense: Najdorf Variation", model.opening?.name)
    }

    /** With a Stockfish for this computer; its path is in the environment variable STOCKFISH. */
    private fun usesEngine(program: File) {
        rule.runOnUiThread {
            model.explore("e2e4 e7e5 g1f3 b8c6 f1b5".split(' '), true)
            model.engine = Engine(File("/none"))
        }
        rule.onNodeWithText("Engine").performClick()
        rule.waitUntil(10_000) { pass(200); model.engineProblem.isNotEmpty() }
        screenshot("chess-no-engine")
        rule.onNodeWithText("Engine").performClick()
        model.engine = Engine(program)
        rule.onNodeWithText("Engine").performClick()
        rule.waitUntil(20_000) { pass(200); (model.analysis?.depth ?: 0) >= 15 }
        assertEquals(3, model.analysis!!.lines.size)
        screenshot("chess-engine")
        pressBack()
        rule.waitUntil(20_000) { pass(200); (model.analysis?.depth ?: 0) >= 10 }
        assertEquals(model.explored.position, model.analysis!!.position)
        rule.onNodeWithText("Engine").performClick()
        pass(200)
        assertEquals(null, model.analysis)
    }

    private fun trains() {
        rule.runOnUiThread { model.train(model.book!!.openings.getValue("Sicilian Defense")) }
        assertTrue(!model.white)
        screenshot("chess-setup")
        rule.onNodeWithText("Start").performScrollTo().performClick()
        pass(600)
        val learning = model.run!!
        assertEquals(Run.Phase.PLAYER, learning.phase)
        assertTrue(learning.guided)
        screenshot("chess-learn")
        while (learning.phase == Run.Phase.PLAYER) {
            onBoard(learning.expected!!, white = false, drag = true)
            pass(if (learning.phase == Run.Phase.OPPONENT) 350 else 0)
        }
        assertEquals(Run.Phase.DONE, learning.phase)
        val line = learning.drill
        pass(5000)
        assertEquals(Run.Phase.DONE, learning.phase) // waits
        screenshot("chess-learn-done")
        val end = line.line.moves.size
        pressBack()
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(end - 2, learning.viewed)
        rule.onNodeWithContentDescription("Forward").performClick()
        screenshot("chess-review")
        rule.onAllNodesWithText("Explore")[1].performScrollTo().performClick() // the first is the tab
        assertEquals(end - 1, model.ply)
        rule.onAllNodesWithText("Train")[0].performClick()
        assertEquals(end - 1, learning.viewed)
        tap("Continue")
        assertTrue(learning.drill != line)
        pass(600)
        assertEquals(Run.Phase.PLAYER, learning.phase)
        tap("Stop")
        tap("Settings")

        tap("3 min")
        rule.onNodeWithText("Start").performScrollTo().performClick()
        pass(600)
        val rush = model.run!!
        while (rush.score == 0) {
            onBoard(rush.expected!!, white = false, drag = false)
            pass(if (rush.phase == Run.Phase.OPPONENT) 350 else 0)
        }
        pass(450)
        while (rush.phase != Run.Phase.OVER) {
            pass(600)
            assertEquals(Run.Phase.PLAYER, rush.phase)
            val wrong = rush.node.position.moves.first { it !in rush.node.next }
            onBoard(wrong, white = false, drag = false)
            assertEquals(Run.Phase.MISTAKE, rush.phase)
            pass(50)
            screenshot("chess-mistake")
            pass(1650)
        }
        rule.onNodeWithText("New best score").assertExists()
        assertEquals(1, model.best)
        screenshot("chess-result")
        tap("Practise missed lines")
        assertEquals(3, model.run!!.toGo)
    }

    private fun endgames() {
        tap("Endgames")
        screenshot("chess-endgames")
        val endgames = model.endgames
        rule.runOnUiThread { endgames.open(endgames.lessons.first { it.title.startsWith("Opposition") }) }
        rule.runOnUiThread { endgames.goTo(2) }
        screenshot("chess-lesson")
        rule.onNodeWithContentDescription("Forward").performClick()
        assertEquals(1, endgames.step)
        pressBack()
        assertEquals(0, endgames.step)
        while (endgames.page + 1 < endgames.lesson!!.pages.size) tap("Next")
        rule.onAllNodesWithText("Train")[1].performClick() // the first is the tab
        assertEquals(Tab.TRAIN, endgames.tab)
        screenshot("chess-exercises")
        pressBack()
        screenshot("chess-endgame-training")
        tap("Rush")
        tap("3 min")
        fun rush() = endgames.rush!!
        fun solve() {
            val puzzle = rush().puzzle
            onBoard(puzzle.solution, puzzle.exercise.white, drag = false)
            assertEquals(Rush.Phase.RIGHT, rush().phase)
            pass(400)
        }
        fun fail() {
            val puzzle = rush().puzzle
            onBoard(puzzle.exercise.start.moves.first { it != puzzle.solution && it.length == 4 }, puzzle.exercise.white, drag = false)
            assertEquals(Rush.Phase.MISTAKE, rush().phase)
        }
        solve()
        solve()
        screenshot("chess-rush")
        repeat(3) {
            fail()
            pass(50)
            screenshot("chess-rush-mistake")
            pass(1700)
        }
        assertEquals("Three mistakes", rush().ending)
        assertEquals(2, endgames.best(Mode.THREE))
        rule.onNodeWithText("New best score").assertExists()
        screenshot("chess-rush-result")
        tap("Done")
        tap("Survival")
        fail()
        pass(3000)
        assertEquals(Rush.Phase.MISTAKE, rush().phase) // waits
        tap("Continue")
        assertEquals(Rush.Phase.PLAYER, rush().phase)
        pressBack()
        assertEquals("Stopped", rush().ending)
        pressBack()
        screenshot("chess-rush-choice")
        pressBack()
        rule.runOnUiThread {
            endgames.train(endgames.lessons.first { it.title.startsWith("Opposition") })
        }
        val program = System.getenv("STOCKFISH") ?: return
        // The tables are copied out of the app here, as on the phone
        model.engine = Engine(File(program), model::endgameTables)
        rule.runOnUiThread {
            val lesson = endgames.drilled!!
            endgames.practise(lesson, lesson.exercises.first { it.start.fen.startsWith("8/4k3/4P3/4K3/8/8/8/8 b") })
        }
        fun myTurn() = rule.waitUntil(10_000) { pass(200); endgames.practice?.phase == Practice.Phase.PLAYER }
        fun stops(phase: Practice.Phase) = rule.waitUntil(10_000) { pass(200); endgames.practice?.phase == phase }
        myTurn()
        val drawn = endgames.practice!!.exercise
        onBoard("e7e8", white = false, drag = false)
        myTurn()
        assertFalse(endgames.failed(drawn))
        screenshot("chess-playing")
        tap("Take back")
        assertTrue(endgames.practice!!.moves.isEmpty())
        assertTrue(endgames.failed(drawn))
        screenshot("chess-taken-back")
        tap("Start again")
        myTurn()
        assertFalse(endgames.practice!!.failed)
        rule.onAllNodesWithText("Explore")[1].performScrollTo().performClick()
        assertEquals(Tab.EXPLORE, endgames.tab)
        rule.onNodeWithContentDescription("Leave this page").performClick()
        assertEquals(Tab.TRAIN, endgames.tab) // back at the exercise
        assertTrue(endgames.practice!!.failed)
        onBoard("e7d8", white = false, drag = false) // to the side: loses
        stops(Practice.Phase.SLIPPED)
        screenshot("chess-slipped")
        tap("Show move")
        rule.waitUntil(10_000) { pass(200); endgames.practice?.hint != null }
        assertEquals("e7e8", endgames.practice?.hint)
        while (endgames.practice!!.phase != Practice.Phase.SOLVED) {
            myTurn()
            val practice = endgames.practice!!
            tap("Show move")
            rule.waitUntil(10_000) { pass(200); practice.hint != null }
            onBoard(practice.hint!!, white = false, drag = true)
            rule.waitUntil(10_000) { pass(200); practice.phase != Practice.Phase.THINKING }
        }
        screenshot("chess-held")
        assertTrue(endgames.failed(endgames.practice!!.exercise))
        // Look around from here, and come back
        rule.onAllNodesWithText("Explore")[1].performScrollTo().performClick()
        assertEquals(Tab.EXPLORE, endgames.tab)
        rule.runOnUiThread { endgames.free!!.goTo(0) }
        val free = endgames.free!!
        rule.waitUntil(10_000) { pass(200); free.analysis?.position == free.start }
        val results = free.analysis!!.lines.associate { free.start.san(it.moves.first()) to resultOf(it.score) }
        assertEquals(mapOf("Ke8" to "Draw", "Kd8" to "White wins", "Kf8" to "White wins"), results)
        screenshot("chess-endgame-explore")
        onBoard("e7d8", white = false, drag = true)
        rule.waitUntil(10_000) { pass(200); free.analysis?.position == free.position }
        assertEquals("White wins", resultOf(free.analysis!!.lines.first().score))
        pressBack()
        assertEquals(0, free.ply)
        rule.onAllNodesWithText("Train")[0].performClick()
        assertEquals(Practice.Phase.SOLVED, endgames.practice!!.phase)
        assertEquals(70, model.endgameTables().list()!!.size)
        rule.onNodeWithContentDescription("Leave this page").performClick()
        assertEquals(null, endgames.practice)
        rule.runOnUiThread { endgames.train(endgames.lessons.first { it.title == "Bishop and knight" }) }
        screenshot("chess-series")
        rule.runOnUiThread { endgames.practise(endgames.drilled!!, endgames.drilled!!.exercises.last()) }
        myTurn()
        screenshot("chess-hard")
        rule.onNodeWithContentDescription("Leave this page").performClick()
        rule.onNodeWithContentDescription("Leave this page").performClick()
        rule.onNodeWithContentDescription("Leave this page").assertDoesNotExist()
        rule.runOnUiThread { endgames.practiseRandom(Material.ROOKS) }
        rule.waitUntil(20_000) { pass(200); endgames.practice != null }
        myTurn()
        screenshot("chess-random")
    }

    @Test
    @Config(qualifiers = "w740dp-h360dp-xhdpi")
    fun landscape() {
        ActivityScenario.launch(MainActivity::class.java).onActivity { activity = it }.use {
            rule.waitUntil(10_000) { pass(); model.book != null }
            rule.runOnUiThread { model.explore(model.book!!.openings.getValue("Ruy Lopez").root, true) }
            screenshot("chess-landscape")
        }
    }
}
