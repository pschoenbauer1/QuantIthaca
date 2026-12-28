package com.quantithaca.pschess

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 1 if White wins, -1 if Black does, 0 for a draw. Also used, with the same limit, by tools/check_endgames.py. */
fun verdict(score: Score): Int = when {
    score.mate != null -> if (score.mate > 0) 1 else -1
    score.centipawns >= 250 -> 1
    score.centipawns <= -250 -> -1
    else -> 0
}

/** Whether nobody can give mate any more: bare kings, or a single bishop or knight besides them. */
val Position.tooLittleLeft: Boolean
    get() = board.filter { it !in ".Kk" }.let { it.isEmpty() || it.length == 1 && it[0] in "BbNn" }

private fun Position.value(white: Boolean): Int = board.sumOf {
    if (it == '.' || it.isUpperCase() != white) 0
    else when (it.lowercaseChar()) { 'q' -> 9; 'r' -> 5; 'b', 'n' -> 3; 'p' -> 1; else -> 0 }.toInt()
}

/**
 * An exercise being played. The engine is the opponent, and tells at once if a move gives away the result.
 * @param think asks the engine about a game: how it began, and the moves since
 */
class Practice(val exercise: Exercise, private val think: suspend (Position, List<String>) -> Analysis) {
    enum class Phase { THINKING, PLAYER, SLIPPED, SOLVED }

    /** All positions so far, one more than moves. */
    var positions by mutableStateOf(listOf(exercise.start))
        private set
    var moves by mutableStateOf(emptyList<String>())
        private set
    var phase by mutableStateOf(Phase.THINKING)
        private set
    var message by mutableStateOf("")
        private set
    var hint by mutableStateOf<String?>(null)
        private set

    /** The move being looked at once play has stopped. */
    var viewed by mutableIntStateOf(0)
        private set

    /** After a wrong move, taking back, a hint or exploring. The player can go on, but it no longer counts as solved. */
    var failed by mutableStateOf(false)
        private set

    val stopped: Boolean get() = phase == Phase.SLIPPED || phase == Phase.SOLVED
    val shown: Position get() = if (stopped) positions[viewed] else positions.last()
    val lastMove: String? get() = moves.getOrNull((if (stopped) viewed else moves.size) - 1)
    val ownMoves: Int get() = (0 until moves.size).count { positions[it].whiteToMove == exercise.white }
    private val sign = if (exercise.white) 1 else -1

    fun view(ply: Int) {
        if (stopped) viewed = ply.coerceIn(0, moves.size)
    }

    /** Lets the engine begin, if it is its turn. */
    suspend fun begin() {
        if (exercise.start.whiteToMove == exercise.white) phase = Phase.PLAYER else reply(think(exercise.start, moves))
    }

    suspend fun play(move: String) {
        if (phase != Phase.PLAYER) return
        hint = null
        message = ""
        add(move)
        phase = Phase.THINKING
        if (ended()) return
        val answer = think(exercise.start, moves)
        val now = verdict(answer.lines.first().score) * sign
        when {
            exercise.goal == Goal.DRAW && now < 0 -> return stop(Phase.SLIPPED, "This move loses.")
            exercise.goal != Goal.DRAW && now <= 0 -> return stop(Phase.SLIPPED, "This move lets the win slip.")
            exercise.goal == Goal.DRAW && ownMoves >= HOLD -> return stop(Phase.SOLVED, "You held the draw.")
            exercise.goal == Goal.WIN && decided() -> return stop(Phase.SOLVED, "Won. The rest is easy.")
        }
        reply(answer)
    }

    private fun reply(answer: Analysis) {
        add(answer.lines.first().moves.first())
        if (!ended()) phase = Phase.PLAYER
    }

    /** Back to the player's last decision. */
    fun takeBack() {
        if (phase == Phase.THINKING) return
        var count = moves.size - 1
        while (count >= 0 && positions[count].whiteToMove != exercise.white) count--
        if (count < 0) return
        moves = moves.take(count)
        positions = positions.take(count + 1)
        failed = true
        hint = null
        message = ""
        phase = Phase.PLAYER
    }

    /** Looking at the results of the moves gives the answer away, unless it is solved already. */
    fun explored() {
        if (phase != Phase.SOLVED) failed = true
    }

    /** Points out the best move; after a slip, for the position before it. */
    suspend fun showMove() {
        if (phase == Phase.SLIPPED) takeBack()
        if (phase != Phase.PLAYER) return
        failed = true
        hint = think(exercise.start, moves).lines.first().moves.first()
    }

    private fun add(move: String) {
        positions = positions + positions.last().play(move)
        moves = moves + move
    }

    private fun stop(phase: Phase, message: String) {
        this.message = message
        viewed = moves.size
        if (phase == Phase.SLIPPED) failed = true
        this.phase = phase
    }

    /** Whether the game is over by the rules. */
    private fun ended(): Boolean {
        val position = positions.last()
        val quiet = moves.indices.reversed().takeWhile { i ->
            positions[i].board[origin(moves[i])] !in "Pp" && positions[i].board[target(moves[i])] == '.'
        }.size
        val draw = when {
            position.moves.isEmpty() -> if (position.inCheck) null else "Stalemate"
            position.tooLittleLeft -> "Nobody can win any more"
            quiet >= 100 -> "50 moves without a capture or a pawn move"
            positions.count { it == position } >= 3 -> "The same position for the third time"
            else -> return false
        }
        val good = if (draw == null) position.whiteToMove != exercise.white else exercise.goal == Goal.DRAW
        stop(if (good) Phase.SOLVED else Phase.SLIPPED, if (draw == null) "Checkmate." else "$draw: a draw.")
        return true
    }

    /** Whether a won position needs no more proof: only a king is left to beat, or a new queen is far ahead. */
    private fun decided(): Boolean {
        val position = positions.last()
        val own = position.board.filter { it.isUpperCase() == exercise.white }.lowercase()
        val lead = position.value(exercise.white) - position.value(!exercise.white)
        val bare = position.value(!exercise.white) == 0
        val promoted = moves.any { it.length == 5 }
        return bare && ('q' in own || 'r' in own) || promoted && lead >= 5
    }

    companion object {
        const val HOLD = 12 // own moves until a draw counts as held
    }
}
