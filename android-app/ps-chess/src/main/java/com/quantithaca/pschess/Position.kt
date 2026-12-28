package com.quantithaca.pschess

import kotlin.math.abs

/** A square is 0..63: a1 is 0, h1 is 7, a8 is 56. Moves are UCI text, such as "e2e4" or "e7e8q". */
fun square(name: String): Int = (name[0] - 'a') + 8 * (name[1] - '1')
fun squareName(square: Int): String = "${'a' + square % 8}${'1' + square / 8}"
fun origin(move: String): Int = square(move)
fun target(move: String): Int = square(move.substring(2))

private val KNIGHT = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
private val DIAGONAL = listOf(1 to 1, 1 to -1, -1 to -1, -1 to 1)
private val STRAIGHT = listOf(1 to 0, 0 to -1, -1 to 0, 0 to 1)

/**
 * An immutable chess position.
 * @param board 64 characters from a1 to h8: upper case for White's pieces, '.' for empty
 * @param castling what is still allowed, as in FEN: "KQkq"
 * @param enPassant the square behind a pawn that just moved two squares, if a pawn stands ready to take it, else -1
 */
data class Position(val board: String, val whiteToMove: Boolean, val castling: String, val enPassant: Int) {

    /** All legal moves. */
    val moves: List<String> by lazy {
        candidates().filter { move ->
            val after = play(move)
            !after.attacked(after.king(whiteToMove), by = !whiteToMove)
        }
    }

    /** For the engine. The move counters at the end are made up. */
    val fen: String
        get() {
            val rows = board.chunked(8).reversed().joinToString("/") { row ->
                row.replace(Regex("\\.+")) { "${it.value.length}" }
            }
            val passed = if (enPassant < 0) "-" else squareName(enPassant)
            return "$rows ${if (whiteToMove) "w" else "b"} ${castling.ifEmpty { "-" }} $passed 0 1"
        }

    val inCheck: Boolean get() = attacked(king(whiteToMove), !whiteToMove)

    fun king(white: Boolean): Int = board.indexOf(if (white) 'K' else 'k')

    fun own(square: Int): Boolean = board[square] != '.' && board[square].isUpperCase() == whiteToMove

    fun play(move: String): Position {
        val from = origin(move)
        val to = target(move)
        val piece = board[from]
        val next = board.toCharArray()
        next[from] = '.'
        next[to] = if (move.length == 5) (if (whiteToMove) move[4].uppercaseChar() else move[4]) else piece
        var behind = -1
        if (piece in "Pp") {
            if (to == enPassant) next[if (whiteToMove) to - 8 else to + 8] = '.'
            val enemy = if (whiteToMove) 'p' else 'P'
            val ready = listOf(-1, 1).any { to % 8 + it in 0..7 && board[to + it] == enemy }
            if (abs(to - from) == 16 && ready) behind = (from + to) / 2
        }
        if (piece in "Kk" && abs(to - from) == 2) {
            val rook = if (to > from) to + 1 else to - 2
            next[(from + to) / 2] = next[rook]
            next[rook] = '.'
        }
        val lost = buildString {
            for (square in listOf(from, to)) when (square) {
                0 -> append('Q')
                7 -> append('K')
                56 -> append('q')
                63 -> append('k')
                4 -> append("KQ")
                60 -> append("kq")
            }
        }
        return Position(String(next), !whiteToMove, castling.filter { it !in lost }, behind)
    }

    /** The move as players write it, such as Nbd7 or exd5. */
    fun san(move: String): String {
        val from = origin(move)
        val to = target(move)
        val piece = board[from].uppercaseChar()
        val after = play(move)
        val takes = board[to] != '.' || piece == 'P' && from % 8 != to % 8
        val text = when {
            piece == 'K' && to - from == 2 -> "O-O"
            piece == 'K' && from - to == 2 -> "O-O-O"
            piece == 'P' -> (if (takes) "${'a' + from % 8}x" else "") + squareName(to) +
                (if (move.length == 5) "=${move[4].uppercaseChar()}" else "")
            else -> {
                val others = moves.map(::origin).distinct().filter { other ->
                    other != from && board[other] == board[from] && squareName(other) + squareName(to) in moves
                }
                val which = when {
                    others.isEmpty() -> ""
                    others.none { it % 8 == from % 8 } -> "${'a' + from % 8}"
                    others.none { it / 8 == from / 8 } -> "${'1' + from / 8}"
                    else -> squareName(from)
                }
                "$piece$which${if (takes) "x" else ""}${squareName(to)}"
            }
        }
        return text + if (!after.inCheck) "" else if (after.moves.isEmpty()) "#" else "+"
    }

    private fun attacked(square: Int, by: Boolean): Boolean {
        fun isPiece(at: Int, kinds: String) =
            board[at].lowercaseChar() in kinds && board[at].isUpperCase() == by
        if (steps(square, KNIGHT, 1).any { isPiece(it, "n") }) return true
        if (steps(square, DIAGONAL + STRAIGHT, 1).any { isPiece(it, "k") }) return true
        if (steps(square, DIAGONAL, 7).any { isPiece(it, "bq") }) return true
        if (steps(square, STRAIGHT, 7).any { isPiece(it, "rq") }) return true
        val pawnRow = if (by) -1 else 1 // a white pawn attacks from the row below
        return steps(square, listOf(-1 to pawnRow, 1 to pawnRow), 1).any { isPiece(it, "p") }
    }

    /** The squares reached in the given directions, up to and including the first piece. */
    private fun steps(square: Int, directions: List<Pair<Int, Int>>, reach: Int): List<Int> = buildList {
        for ((dx, dy) in directions) {
            var x = square % 8
            var y = square / 8
            for (step in 1..reach) {
                x += dx
                y += dy
                if (x !in 0..7 || y !in 0..7) break
                add(x + 8 * y)
                if (board[x + 8 * y] != '.') break
            }
        }
    }

    /** Moves by the rules of each piece, which may still leave the king in check. */
    private fun candidates(): List<String> = buildList {
        for (from in board.indices) {
            if (!own(from)) continue
            val name = squareName(from)
            when (board[from].lowercaseChar()) {
                'p' -> for (to in pawnTargets(from)) {
                    if (to / 8 == 0 || to / 8 == 7) "qrbn".forEach { add(name + squareName(to) + it) }
                    else add(name + squareName(to))
                }
                'n' -> steps(from, KNIGHT, 1).filterNot(::own).forEach { add(name + squareName(it)) }
                'b' -> steps(from, DIAGONAL, 7).filterNot(::own).forEach { add(name + squareName(it)) }
                'r' -> steps(from, STRAIGHT, 7).filterNot(::own).forEach { add(name + squareName(it)) }
                'q' -> steps(from, DIAGONAL + STRAIGHT, 7).filterNot(::own).forEach { add(name + squareName(it)) }
                'k' -> {
                    steps(from, DIAGONAL + STRAIGHT, 1).filterNot(::own).forEach { add(name + squareName(it)) }
                    // Castling: nothing in between, and no attack on the king's square or the one it passes
                    fun free(vararg squares: Int) = squares.all { board[it] == '.' }
                    fun safe(vararg squares: Int) = squares.none { attacked(it, !whiteToMove) }
                    val (short, long) = if (whiteToMove) 'K' to 'Q' else 'k' to 'q'
                    if (short in castling && free(from + 1, from + 2) && safe(from, from + 1)) add(name + squareName(from + 2))
                    if (long in castling && free(from - 1, from - 2, from - 3) && safe(from, from - 1)) add(name + squareName(from - 2))
                }
            }
        }
    }

    private fun pawnTargets(from: Int): List<Int> = buildList {
        val up = if (whiteToMove) 8 else -8
        if (board[from + up] == '.') {
            add(from + up)
            if (from / 8 == (if (whiteToMove) 1 else 6) && board[from + 2 * up] == '.') add(from + 2 * up)
        }
        for (side in listOf(-1, 1)) {
            if (from % 8 + side !in 0..7) continue
            val to = from + up + side
            if (to == enPassant || board[to] != '.' && !own(to)) add(to)
        }
    }

    companion object {
        val START = Position(
            "RNBQKBNR" + "PPPPPPPP" + ".".repeat(32) + "pppppppp" + "rnbqkbnr",
            whiteToMove = true, castling = "KQkq", enPassant = -1,
        )

        /** Reads the board and the side to move; castling and en passant may be left out. */
        fun fromFen(fen: String): Position {
            val parts = fen.trim().split(' ')
            val board = parts[0].split('/').reversed().joinToString("") { row ->
                row.map { if (it.isDigit()) ".".repeat(it.digitToInt()) else "$it" }.joinToString("")
            }
            require(board.length == 64) { "Not a position: $fen" }
            val passed = parts.getOrElse(3) { "-" }
            return Position(board, parts[1] == "w", parts.getOrElse(2) { "-" }.replace("-", ""), if (passed == "-") -1 else square(passed))
        }
    }
}
