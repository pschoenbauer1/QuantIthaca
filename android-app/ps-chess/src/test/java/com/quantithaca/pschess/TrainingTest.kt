package com.quantithaca.pschess

import com.quantithaca.pschess.Run.Phase
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryProgress : Progress {
    val streaks = mutableMapOf<String, Int>()
    val bests = mutableMapOf<String, Int>()
    override fun streak(line: String) = streaks[line] ?: 0
    override fun setStreak(line: String, streak: Int) { streaks[line] = streak }
    override fun best(run: String) = bests[run] ?: 0
    override fun setBest(run: String, score: Int) { bests[run] = score }
}

class TrainingTest {
    private val book = BOOK
    private val progress = MemoryProgress()

    private fun opening(name: String) = book.openings.getValue(name)
    private fun run(name: String, white: Boolean, mode: Mode) =
        Run(book, drills(opening(name), white, false), mode, progress)

    private fun Run.untilPlayer() {
        while (phase != Phase.PLAYER && phase != Phase.OVER) proceed()
    }

    private fun Run.wrongMove() = node.position.moves.first { it !in node.next }

    @Test
    fun bookIsComplete() {
        assertEquals(3865, book.lines.size)
        for (line in book.lines) {
            var position = Position.START
            for (move in line.moves) {
                assertTrue("${line.name}: $move", move in position.moves)
                position = position.play(move)
            }
        }
    }

    /** The positions merged by the Python script are the same by this app's rules. */
    @Test
    fun gamesFitTheRules() {
        val seen = hashSetOf(book.start)
        val queue = ArrayDeque(seen)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            assertTrue(node.edges.sumOf { it.games } <= node.games)
            assertEquals(node.edges.sortedByDescending { it.games }.map { it.games }, node.edges.map { it.games })
            for (edge in node.edges) {
                assertTrue(edge.move in node.position.moves)
                assertTrue(edge.blackWins >= 0)
                val after = node.position.play(edge.move)
                assertEquals(after.board, edge.to.position.board)
                assertEquals(after.castling, edge.to.position.castling)
                if (seen.add(edge.to)) queue += edge.to
            }
        }
        println("${book.start.games} games, ${seen.size} positions")
        assertEquals("e4", book.start.main!!.san)
    }

    @Test
    fun linesFromGames() {
        var most = 0
        for (opening in book.openings.values) for (white in listOf(true, false)) {
            val drills = playedDrills(book, opening, white, false)
            most = maxOf(most, drills.size)
            for (drill in drills) {
                assertTrue(drill.ownMoves in 1..6)
                assertTrue(opening.name, drill.isOwn(drill.line.moves.size - 1))
                assertTrue(drill.line.moves.take(opening.root.size) == opening.root)
            }
        }
        println("at most $most lines")
        for (name in listOf("Sicilian Defense", "Ruy Lopez", "Caro-Kann Defense", "London System")) {
            val opening = book.search(name).first()
            val drills = playedDrills(book, opening, opening.whitesOpening, false)
            println("${opening.name}: ${drills.size}; likeliest ${written(drills.maxBy { it.chance!! }.line.moves)}")
            assertTrue(drills.size > 5)
        }
    }

    @Test
    fun otherCommonMovesAreFine() {
        fun start(mode: Mode) = Run(book, playedDrills(book, opening("Sicilian Defense"), false, false), mode, progress)
        /** Plays until there is a second common move, and returns it. */
        fun Run.other(): Edge {
            repeat(1000) {
                untilPlayer()
                node.edges.drop(1).find { it.common && it.share >= 0.15 && it.move != expected }?.let { return it }
                play(expected!!)
            }
            error("none found")
        }
        val rush = start(Mode.SURVIVAL)
        val before = rush.ply
        rush.play(rush.other().move)
        assertEquals(0, rush.mistakes)
        assertTrue(rush.ply > before)
        val score = rush.score
        while (rush.score == score) if (rush.phase == Phase.PLAYER) rush.play(rush.expected!!) else rush.proceed()

        val learning = start(Mode.LEARN)
        learning.play(learning.other().move)
        assertEquals(Phase.PLAYER, learning.phase)
        assertTrue(learning.message, "is good too" in learning.message)
        assertTrue(learning.missed.isEmpty())
        learning.play(learning.wrongMove())
        assertEquals(1, learning.missed.size)
    }

    @Test
    fun findsOpenings() {
        assertEquals("Sicilian Defense", book.search("").first().name)
        assertEquals("Sicilian Defense: Najdorf Variation", book.search("najdorf").first().name)
        assertEquals("Grünfeld Defense", book.search("grunfeld").first().name)
        assertEquals("King's Indian Defense", book.search("kings indian").first().name)
        assertEquals("1. e4 c5", written(opening("Sicilian Defense").root))
        assertFalse(opening("Sicilian Defense").whitesOpening)
        assertTrue(opening("Ruy Lopez").whitesOpening)
        assertTrue(book.variations(opening("Sicilian Defense")).any { it.name == "Sicilian Defense: Najdorf Variation" })
    }

    /** Every opening can be trained as either side, and every line played to its end. */
    @Test
    fun allOpeningsWork() {
        for (opening in book.openings.values) for (white in listOf(true, false)) for (full in listOf(true, false)) {
            val drills = drills(opening, white, full)
            // Black has nothing to play in an opening that is a single first move
            if (drills.isEmpty()) assertTrue(opening.name, !white && opening.lines.all { it.moves.size == 1 })
        }
        for (name in listOf("Sicilian Defense", "Italian Game", "Queen's Gambit Declined")) {
            for (white in listOf(true, false)) {
                val run = run(name, white, Mode.SURVIVAL)
                repeat(500) {
                    run.untilPlayer()
                    run.play(run.expected!!)
                }
                assertEquals(0, run.mistakes)
                assertTrue(run.score > 50)
            }
        }
    }

    @Test
    fun threeMistakesEndARush() {
        val run = run("Italian Game", true, Mode.THREE)
        run.untilPlayer()
        repeat(3) {
            assertEquals(Phase.PLAYER, run.phase)
            run.play(run.wrongMove())
            assertEquals(Phase.MISTAKE, run.phase)
            run.untilPlayer()
        }
        assertEquals(Phase.OVER, run.phase)
        assertEquals("Three mistakes", run.ending)
        assertEquals(3, run.missed.size)
    }

    @Test
    fun finishedLinesWaitWithoutAClock() {
        for (mode in Mode.entries) {
            val run = run("Italian Game", true, mode)
            while (run.phase != Phase.DONE) if (run.phase == Phase.PLAYER) run.play(run.expected!!) else run.proceed()
            assertEquals(mode.seconds == null, run.waiting)
            val end = run.node
            run.view(0)
            assertEquals(if (run.waiting) book.start else end, run.shown)
            run.view(999)
            assertEquals(end, run.shown)
        }
        val run = run("Italian Game", true, Mode.SURVIVAL)
        run.untilPlayer()
        run.play(run.wrongMove())
        assertTrue(run.waiting)
        assertEquals(run.node, run.shown)
        run.view(999) // the rest of the missed line can be seen too
        assertEquals(book.node(run.drill.line.moves), run.shown)
        run.proceed()
        assertFalse(run.waiting)
    }

    @Test
    fun clockEndsARush() {
        val run = run("Italian Game", true, Mode.THREE)
        run.tick(179_999)
        assertTrue(run.phase != Phase.OVER)
        run.tick(1)
        assertEquals(Phase.OVER, run.phase)
    }

    @Test
    fun otherBookMovesGetOneWarning() {
        val run = Run(book, drills(opening("Ruy Lopez"), true, true), Mode.SURVIVAL, progress)
        assertEquals("e2e4", run.expected)
        run.play("d2d4")
        assertEquals(0, run.mistakes)
        assertTrue(run.message.startsWith("d4 is a book move"))
        run.play("d2d4")
        assertEquals(1, run.mistakes)
    }

    @Test
    fun learningGoesFromArrowsToMemory() {
        val name = "Sicilian Defense: Najdorf Variation"
        val run = run(name, true, Mode.LEARN)
        val count = run.toGo
        assertTrue(run.guided)
        var turns = 0
        while (run.phase != Phase.OVER && turns++ < 5000) {
            run.untilPlayer()
            run.expected?.let(run::play)
        }
        assertEquals("All lines played", run.ending)
        // Lines of one name may be reached from each other, but each is played from memory in the end
        assertEquals(count, run.score)
        assertTrue(drills(opening(name), true, false).all(progress::learned))
    }

    @Test
    fun aMissedLineComesBack() {
        val run = run("Italian Game: Evans Gambit", true, Mode.LEARN)
        run.untilPlayer()
        val before = run.toGo
        run.play(run.wrongMove())
        assertTrue(run.guided)
        assertEquals(Phase.PLAYER, run.phase)
        while (run.phase != Phase.DONE) if (run.phase == Phase.PLAYER) run.play(run.expected!!) else run.proceed()
        assertEquals(before, run.toGo)
        assertEquals(0, progress.streak(run.drill.key))
    }

    companion object {
        private val BOOK = Book.parse(
            File("src/main/assets/openings.tsv").readText(), File("src/main/assets/games.txt").readText(),
        )
    }
}
