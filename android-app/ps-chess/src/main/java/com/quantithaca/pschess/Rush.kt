package com.quantithaca.pschess

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.random.Random

/** A position in which only [solution] wins, or holds the draw. @param level from 0, easy, to 9 */
class Puzzle(val exercise: Exercise, val solution: String, val level: Int)

/** Reads assets/puzzles.txt, which tools/build_puzzles.py makes with the endgame tables. */
fun readPuzzles(text: String): List<Puzzle> = text.lines().filter { it.isNotEmpty() }.map { row ->
    val (level, goal, move, fen) = row.split(' ', limit = 4)
    val start = Position.fromFen(fen)
    Puzzle(Exercise(start, start.whiteToMove, if (goal == "win") Goal.WIN else Goal.DRAW), move, level.toInt())
}

/** Endgame positions one after another, slowly getting harder, until three mistakes or the end of the time. */
class Rush(puzzles: List<Puzzle>, val mode: Mode, random: Random = Random.Default) {
    enum class Phase { PLAYER, RIGHT, MISTAKE, OVER }

    // Each level comes up a few times before the next; after the hardest, all that are left
    private val queue = ArrayDeque(
        puzzles.shuffled(random).groupBy { it.level }.toSortedMap().values.let { levels ->
            levels.flatMap { it.take(PER_LEVEL) } + levels.flatMap { it.drop(PER_LEVEL) }.shuffled(random)
        },
    )
    var puzzle by mutableStateOf(queue.removeFirst())
        private set
    var phase by mutableStateOf(Phase.PLAYER)
        private set
    var score by mutableIntStateOf(0)
        private set
    var millisLeft by mutableLongStateOf((mode.seconds ?: 0) * 1000L)
        private set
    var missed by mutableStateOf(emptyList<Puzzle>())
        private set
    var ending = ""
        private set

    /** The board: with the right move once it has been played. */
    val shown: Position get() = puzzle.exercise.start.let { if (phase == Phase.RIGHT) it.play(puzzle.solution) else it }

    /** Without a clock, a mistake stays on the board until the player goes on. */
    val waiting: Boolean get() = phase == Phase.MISTAKE && mode.seconds == null
    val pause: Long get() = if (phase == Phase.MISTAKE) 1600 else 350

    fun play(move: String) {
        if (phase != Phase.PLAYER) return
        if (move == puzzle.solution) {
            score++
            phase = Phase.RIGHT
        } else {
            missed = missed + puzzle
            phase = Phase.MISTAKE
        }
    }

    fun proceed() {
        when {
            phase != Phase.RIGHT && phase != Phase.MISTAKE -> {}
            missed.size >= 3 -> end("Three mistakes")
            queue.isEmpty() -> end("All positions played")
            else -> {
                puzzle = queue.removeFirst()
                phase = Phase.PLAYER
            }
        }
    }

    fun tick(millis: Long) {
        if (mode.seconds == null || phase == Phase.OVER) return
        millisLeft = (millisLeft - millis).coerceAtLeast(0)
        if (millisLeft == 0L) end("Time's up")
    }

    fun end(reason: String) {
        ending = reason
        phase = Phase.OVER
    }

    private companion object {
        const val PER_LEVEL = 4
    }
}
