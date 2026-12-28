package com.quantithaca.pschess

import com.quantithaca.pschess.Practice.Phase
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class EndgameTest {
    private fun asset(name: String) = File("src/main/assets/$name").readText()
    private val lessons = readLessons(asset("endgames.txt"), asset("exercises.txt"))

    @Test
    fun readsLessons() {
        assertTrue(lessons.size >= 20)
        for (lesson in lessons) {
            assertTrue(lesson.title, lesson.pages.isNotEmpty() && lesson.exercises.isNotEmpty())
            assertTrue(lesson.section.isNotEmpty() && lesson.summary.isNotEmpty() && !lesson.summary.startsWith("page"))
            for (page in lesson.pages) {
                assertTrue(lesson.title, page.text.length > 40)
                assertTrue(page.result in listOf("White wins", "Draw", "Black wins"))
            }
        }
        for (lesson in lessons) {
            assertTrue(lesson.title, lesson.exercises.size >= 8)
            assertEquals(lesson.title, listOf(0, 1, 2), lesson.exercises.map { it.level }.distinct())
        }
        val all = lessons.flatMap { it.exercises }
        assertEquals(all.size, all.map { it.key }.toSet().size)
        assertEquals("1… Kd6", numbered(lessons.first { it.title.startsWith("Opposition") }.pages[0].moves, lessons.first { it.title.startsWith("Opposition") }.pages[0].start).first())
    }

    @Test
    fun randomPositionsAreLegal() {
        for (material in Material.entries) repeat(50) {
            val position = material.position(it % 2 == 0, Random(it))
            assertEquals((material.white + material.black).toSortedSet(), position.board.filter { c -> c != '.' }.toSortedSet())
            assertTrue(position.moves.isNotEmpty())
        }
    }

    /** An opponent that plays given moves and always gives the same opinion. */
    private fun scripted(exercise: Exercise, score: Score, vararg replies: String): Practice {
        val queue = ArrayDeque(replies.toList())
        return Practice(exercise) { start, moves ->
            val now = moves.fold(start) { position, move -> position.play(move) }
            Analysis(now, 1, listOf(EngineLine(score, listOf(queue.removeFirstOrNull() ?: now.moves.first()))))
        }
    }

    @Test
    fun stalemateAndMate() = runBlocking {
        val exercise = Exercise(Position.fromFen("k7/8/2K5/8/8/8/8/1Q6 w"), true, Goal.MATE)
        val practice = scripted(exercise, Score(0, 1))
        practice.begin()
        practice.play("b1b6")
        assertEquals(Phase.SLIPPED, practice.phase)
        assertTrue(practice.message.startsWith("Stalemate"))
        practice.takeBack()
        assertEquals(exercise.start, practice.shown)
        practice.play("b1b7")
        assertEquals(Phase.SOLVED, practice.phase)
        assertTrue(practice.failed)

        // Taking back a good move, or exploring, fails too; exploring afterwards doesn't
        fun fresh() = scripted(Exercise(Position.fromFen("7k/8/8/8/8/8/8/KR6 w"), true, Goal.MATE), Score(900))
        val back = fresh()
        back.begin()
        back.play("b1c1")
        assertFalse(back.failed)
        back.takeBack()
        assertTrue(back.failed)
        assertTrue(back.moves.isEmpty())
        assertTrue(fresh().apply { begin(); explored() }.failed)
        val solved = scripted(exercise, Score(0, 1))
        solved.begin()
        solved.play("b1b7")
        solved.explored()
        assertFalse(solved.failed)
    }

    @Test
    fun repeatingIsADraw() = runBlocking {
        val start = Position.fromFen("7k/8/8/8/8/8/8/KR6 w")
        val practice = scripted(Exercise(start, true, Goal.MATE), Score(900), "h8h7", "h7h8", "h8h7", "h7h8")
        practice.begin()
        for (move in listOf("b1c1", "c1b1", "b1c1", "c1b1")) practice.play(move)
        assertEquals(Phase.SLIPPED, practice.phase)
        assertTrue("third time" in practice.message)
    }

    @Test
    fun rush() {
        val puzzles = readPuzzles(File("src/main/assets/puzzles.txt").readText())
        assertTrue(puzzles.size > 900)
        for (puzzle in puzzles) assertTrue(puzzle.solution in puzzle.exercise.start.moves)

        val rush = Rush(puzzles, Mode.THREE, Random(1))
        var level = 0
        repeat(40) {
            assertTrue(rush.puzzle.level >= level)
            level = rush.puzzle.level
            rush.play(rush.puzzle.solution)
            assertEquals(Rush.Phase.RIGHT, rush.phase)
            rush.proceed()
        }
        assertEquals(40, rush.score)
        repeat(3) {
            assertEquals(Rush.Phase.PLAYER, rush.phase)
            rush.play(rush.shown.moves.first { it != rush.puzzle.solution })
            assertFalse(rush.waiting)
            rush.proceed()
        }
        assertEquals("Three mistakes", rush.ending)
        Rush(puzzles, Mode.FIVE).let { it.tick(300_000); assertEquals("Time's up", it.ending) }
        Rush(puzzles, Mode.SURVIVAL).let { survival ->
            survival.play(survival.shown.moves.first { it != survival.puzzle.solution })
            assertTrue(survival.waiting)
        }
    }

    /** The engine plays both sides of every exercise: all can be solved, and nothing is judged wrongly on the way. */
    @Test
    fun everyExerciseCanBeSolved() = runBlocking {
        val program = System.getenv("STOCKFISH")
        assumeTrue(program != null)
        val engine = Engine(File(program!!)) { File("src/main/assets/syzygy").absoluteFile }
        val problems = mutableListOf<String>()
        val random = Material.entries.map { it.exercise(Random(1)) { p -> engine.think(p, 60).lines.first().score } }
        // All of them take long, so usually only the easiest and the hardest of each lesson
        val all = System.getenv("ALL_EXERCISES") != null
        val chosen = lessons.flatMap { if (all) it.exercises else listOf(it.exercises.first(), it.exercises.last()) }
        for (exercise in chosen + random) {
            val practice = Practice(exercise) { start, moves -> engine.think(start, 120, moves) }
            practice.begin()
            while (practice.phase == Phase.PLAYER && practice.ownMoves < 70) {
                practice.play(engine.think(exercise.start, 120, practice.moves).lines.first().moves.first())
            }
            println("${exercise.title} ${exercise.start.fen}: ${practice.phase} after ${practice.ownMoves}: ${practice.message}")
            if (practice.phase != Phase.SOLVED) problems += "${exercise.start.fen}: ${practice.phase} ${practice.message} ${written(practice.moves, exercise.start)}"
            assertFalse(practice.failed)
        }
        engine.close()
        assertEquals("", problems.joinToString("\n"))
    }
}
