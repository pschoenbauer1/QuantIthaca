package com.quantithaca.pschess

import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class EngineTest {
    private fun after(moves: String) = moves.split(' ').fold(Position.START) { position, move -> position.play(move) }

    @Test
    fun describesPositions() {
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", Position.START.fen)
        assertEquals("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 1", after("e2e4 d7d5 e4e5 f7f5").fen)
    }

    @Test
    fun readsAnswersFromWhitesSide() {
        val row = "info depth 12 seldepth 15 multipv 2 score cp -30 nodes 1 nps 1 time 66 pv e7e5 g1f3"
        val (number, depth, line) = readInfo(row, whiteToMove = false)!!
        assertEquals(2 to 12, number to depth)
        assertEquals("+0.30", line.score.text)
        assertEquals(listOf("e7e5", "g1f3"), line.moves)
        val mate = readInfo("info depth 5 score mate 2 nodes 1 pv d8h4", whiteToMove = false)!!.third.score
        assertEquals("-#2", mate.text)
        assertEquals(0f, mate.whiteShare)
        assertEquals(0.5f, Score(0).whiteShare)
        assertNull(readInfo("info depth 12 multipv 1 score cp 5 upperbound nodes 1 pv e7e5", true))
        assertNull(readInfo("info string NNUE evaluation enabled", true))
    }

    @Test
    fun writesLinesFromTheMiddle() {
        assertEquals("3… a6 4. Ba4", written(listOf("a7a6", "b5a4"), after("e2e4 e7e5 g1f3 b8c6 f1b5"), 5))
    }

    @Test
    fun saysWhenItCannotRun() {
        assertThrows(IOException::class.java) { runBlocking { Engine(File("/none")).analyse(Position.START).first() } }
    }

    /** Needs a Stockfish for this computer; its path is in the environment variable STOCKFISH. */
    @Test
    fun analyses() = runBlocking {
        val program = System.getenv("STOCKFISH")
        assumeTrue(program != null)
        val engine = Engine(File(program!!))
        withTimeout(60_000) {
            // Fool's mate, one move before the end
            val mate = engine.analyse(after("f2f3 e7e5 g2g4")).takeWhile { it.depth < 8 }.last()
            assertEquals("-#1", mate.lines.first().score.text)
            assertEquals("d8h4", mate.lines.first().moves.first())
            // Leaving early many times must not mix up the answers
            for (move in Position.START.moves + Position.START.moves) {
                val position = Position.START.play(move)
                val answer = engine.analyse(position).first()
                assertTrue(answer.lines.first().moves.first() in position.moves)
            }
            engine.close()
            assertEquals(3, engine.analyse(Position.START).takeWhile { it.depth < 10 }.last().lines.size)
            engine.close()
        }
    }
}
