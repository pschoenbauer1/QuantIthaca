package com.quantithaca.pschess

import kotlin.random.Random

enum class Goal { MATE, WIN, DRAW }

/**
 * A position to play out against the engine.
 * @param level from 0, easy, to 2
 * @param mateIn how many moves the mate takes at best, or 0
 */
data class Exercise(val start: Position, val white: Boolean, val goal: Goal, val level: Int = 0, val mateIn: Int = 0) {
    val key get() = "endgame:${start.fen}"
    val title: String
        get() = when (goal) {
            Goal.MATE -> "Give mate"
            Goal.WIN -> "Win"
            Goal.DRAW -> "Hold the draw"
        } + " as ${if (white) "White" else "Black"}"
}

/**
 * One position of a lesson, with its explanation.
 * @param result who wins, such as "White wins"
 * @param moves an example of how it goes on
 */
class LessonPage(
    val start: Position,
    val result: String,
    val text: String,
    val marks: List<Int>,
    val arrows: List<String>,
    val moves: List<String>,
)

class Lesson(val section: String, val title: String, val summary: String, val pages: List<LessonPage>, val exercises: List<Exercise>)

/**
 * Reads assets/endgames.txt, which tools/check_endgames.py checks.
 * @param series assets/exercises.txt, made by tools/build_exercises.py: the exercises of each lesson, from easy to hard
 */
fun readLessons(text: String, series: String): List<Lesson> {
    val exercises = series.split(Regex("(?m)^## ")).drop(1).associate { part ->
        val rows = part.trim().lines()
        rows[0] to rows.drop(1).map { row ->
            val (level, mateIn, goal, side, fen) = row.split(' ', limit = 5)
            Exercise(Position.fromFen(fen), side == "white", Goal.valueOf(goal.uppercase()), level.toInt(), mateIn.toInt())
        }
    }
    val lessons = mutableListOf<Lesson>()
    var section = ""
    for (part in text.split(Regex("(?m)^(?=#)")).filter { it.isNotBlank() }) {
        val rows = part.trim().lines()
        if (!rows[0].startsWith("## ")) {
            section = rows[0].removePrefix("# ")
            continue
        }
        val blocks = rows.drop(1).joinToString("\n").split(Regex("(?m)^(?=page )|\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val pages = blocks.filter { it.startsWith("page ") }.map(::readPage)
        val title = rows[0].removePrefix("## ")
        lessons += Lesson(section, title, blocks[0], pages, exercises.getValue(title))
    }
    return lessons
}

private fun readPage(block: String): LessonPage {
    val rows = block.lines()
    val (fen, result) = rows[0].removePrefix("page ").split(" | ")
    fun words(kind: String) = rows.find { it.startsWith("$kind ") }?.split(' ')?.drop(1).orEmpty()
    val start = Position.fromFen(fen)
    var position = start
    val moves = words("moves").map { san ->
        position.moves.first { position.san(it) == san }.also { position = position.play(it) }
    }
    val text = rows.drop(1).filterNot { row -> listOf("marks ", "arrows ", "moves ").any(row::startsWith) }.joinToString("\n")
    return LessonPage(start, result, text, words("marks").map(::square), words("arrows"), moves)
}

/**
 * Pieces for random positions; White is always the stronger side.
 * @param wins,draws which results occur often enough to practise. The player wins as White, or holds as Black.
 */
enum class Material(val label: String, val white: String, val black: String, val wins: Boolean = true, val draws: Boolean = false) {
    QUEEN("Queen", "KQ", "k"),
    ROOK("Rook", "KR", "k"),
    BISHOPS("Two bishops", "KBB", "k"),
    BISHOP_KNIGHT("Bishop and knight", "KBN", "k"),
    PAWN("Pawn", "KP", "k", draws = true),
    PAWNS("Pawn against pawn", "KP", "kp", draws = true),
    QUEEN_PAWN("Queen against pawn", "KQ", "kp", draws = true),
    ROOK_PAWN("Rook against pawn", "KR", "kp", draws = true),
    ROOKS("Rook and pawn against rook", "KRP", "kr", draws = true),
    QUEEN_ROOK("Queen against rook", "KQ", "kr"),
    ROOK_BISHOP("Rook against bishop", "KR", "kb", wins = false, draws = true),
    ROOK_KNIGHT("Rook against knight", "KR", "kn", wins = false, draws = true),
    ;

    /** Any legal position with these pieces in which nothing can be taken at once. */
    fun position(whiteToMove: Boolean, random: Random): Position {
        while (true) {
            val board = CharArray(64) { '.' }
            for (piece in white + black) {
                val free = board.indices.filter { square ->
                    board[square] == '.' && when (piece) {
                        'P' -> square / 8 in 1..5
                        // Against a queen or rook, only a far advanced pawn is interesting
                        'p' -> square / 8 in if ('Q' in white) 1..1 else if ('R' in white) 2..4 else 2..6
                        else -> true
                    }
                }
                board[free.random(random)] = piece
            }
            val position = Position(String(board), whiteToMove, "", -1)
            val other = position.copy(whiteToMove = !whiteToMove)
            fun Position.takes() = moves.any { board[target(it)] != '.' }
            val bishops = board.indices.filter { board[it] == 'B' }.map { (it / 8 + it % 8) % 2 }
            if (this == BISHOPS && bishops.toSet().size < 2) continue
            if (position.inCheck || other.inCheck || position.takes() || other.takes() || position.moves.isEmpty()) continue
            return position
        }
    }

    /** @param think asks the engine about a position */
    suspend fun exercise(random: Random = Random.Default, think: suspend (Position) -> Score): Exercise {
        val win = wins && (!draws || random.nextBoolean())
        while (true) {
            val position = position(whiteToMove = win, random)
            if (verdict(think(position)) != (if (win) 1 else 0)) continue
            val goal = if (!win) Goal.DRAW else if (black == "k" && 'P' !in white) Goal.MATE else Goal.WIN
            return Exercise(position, white = win, goal)
        }
    }
}
