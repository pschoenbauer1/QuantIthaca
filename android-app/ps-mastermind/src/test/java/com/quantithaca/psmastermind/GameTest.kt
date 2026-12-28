package com.quantithaca.psmastermind

import com.quantithaca.psmastermind.Peg.BLUE
import com.quantithaca.psmastermind.Peg.GREEN
import com.quantithaca.psmastermind.Peg.ORANGE
import com.quantithaca.psmastermind.Peg.RED
import com.quantithaca.psmastermind.Peg.YELLOW
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameTest {
    private val secret = listOf(RED, RED, GREEN, BLUE)

    private fun Game.enter(row: List<Peg>) = row.fold(this) { game, peg -> game.place(peg) }.guess()

    @Test
    fun scoresCountEachPegOnce() {
        assertEquals(Score(4, 0), score(secret, secret))
        assertEquals(Score(0, 0), score(secret, List(4) { YELLOW }))
        assertEquals(Score(2, 0), score(secret, List(4) { RED }))
        assertEquals(Score(0, 4), score(secret, listOf(GREEN, BLUE, RED, RED)))
        assertEquals(Score(1, 2), score(secret, listOf(RED, GREEN, RED, ORANGE)))
    }

    @Test
    fun pegsFillTheSelectedHole() {
        val game = Game(secret).place(RED).place(GREEN).place(BLUE).tap(1).tap(1)
        assertEquals(listOf(RED, null, BLUE, null), game.current)
        assertEquals(1, game.selected)
        assertEquals(game, game.guess()) // incomplete
        val full = game.place(YELLOW).place(ORANGE)
        assertEquals(listOf(RED, YELLOW, BLUE, ORANGE), full.current)
        assertEquals(full, full.place(RED)) // nothing selected
        assertEquals(listOf(RED, YELLOW, GREEN, ORANGE), full.tap(2).place(GREEN).current)
    }

    @Test
    fun selectionMovesToTheNextEmptyHole() {
        val game = Game(secret).tap(2).place(RED)
        assertEquals(listOf(null, null, RED, null), game.current)
        assertEquals(3, game.selected)
        assertEquals(0, game.place(BLUE).selected)
        assertEquals(0, game.place(BLUE).tap(1).place(GREEN).selected)
        assertEquals(0, game.tap(0).tap(0).selected) // tapping an empty hole twice changes nothing
    }

    @Test
    fun endsWhenSolvedOrOutOfGuesses() {
        assertTrue(Game(secret).enter(secret).won)
        val wrong = List(4) { YELLOW }
        val nine = (1..9).fold(Game(secret)) { game, _ -> game.enter(wrong) }
        assertFalse(nine.over)
        assertTrue(nine.enter(secret).won)
        val lost = nine.enter(wrong)
        assertTrue(lost.over && !lost.won)
        assertEquals(lost, lost.enter(secret))
    }

    @Test
    fun secretsFollowTheDuplicatesSetting() {
        val random = Random(1)
        assertTrue((1..200).all { Game.start(false, random).secret.toSet().size == CODE_LENGTH })
        assertTrue((1..200).any { Game.start(true, random).secret.toSet().size < CODE_LENGTH })
    }

    @Test
    fun storedGamesComeBack() {
        val game = Game(secret).enter(listOf(RED, GREEN, RED, ORANGE)).place(BLUE)
        assertEquals(game, Game.decode(game.encode()))
        for (bad in listOf("", "0012", "0012 ---", "00-2 ----", "0019 ----", "0012 ---- 1-11")) assertNull(Game.decode(bad))
    }
}
