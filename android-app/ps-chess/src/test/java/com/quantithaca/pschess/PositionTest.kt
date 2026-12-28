package com.quantithaca.pschess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionTest {
    private fun position(fen: String) = Position.fromFen(fen)

    private fun count(position: Position, depth: Int): Int =
        if (depth == 0) 1 else position.moves.sumOf { count(position.play(it), depth - 1) }

    /** Published move counts (chessprogramming.org/Perft_Results), covering castling, pins, promotion, en passant. */
    @Test
    fun findsAllLegalMoves() {
        assertEquals(8902, count(Position.START, 3))
        assertEquals(97862, count(position("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 3))
        assertEquals(43238, count(position("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 4))
        assertEquals(9467, count(position("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 3))
        assertEquals(62379, count(position("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 3))
    }

    @Test
    fun writesMoves() {
        assertEquals(
            "1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Bxc6 dxc6 5. O-O",
            written("e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5c6 d7c6 e1g1".split(' ')),
        )
        assertEquals("1. f3 e5 2. g4 Qh4#", written("f2f3 e7e5 g2g4 d8h4".split(' ')))
        // One knight is pinned, so the other needs no file
        val pinned = position("4k3/8/8/8/1b6/2N5/8/4K1N1 w - -")
        assertTrue("c3e2" !in pinned.moves)
        assertEquals("Ne2", pinned.san("g1e2"))
    }
}
