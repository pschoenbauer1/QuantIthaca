package com.quantithaca.pschess

import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What the engine thinks of a position, always seen from White.
 * @param centipawns the advantage in hundredths of a pawn; without meaning if there is a [mate]
 * @param mate moves until mate: positive if White wins, negative if Black does
 */
data class Score(val centipawns: Int, val mate: Int? = null) {
    val text: String
        get() = if (mate != null) (if (mate < 0) "-" else "") + "#${abs(mate)}"
        // Known from the endgame tables, without the number of moves
        else if (abs(centipawns) > 15_000) (if (centipawns > 0) "1–0" else "0–1")
        else "%+.2f".format(Locale.ROOT, centipawns / 100.0)

    /** White's part of the evaluation bar, from 0 to 1. The curve is the one Lichess uses. */
    val whiteShare: Float
        get() = if (mate != null) (if (mate > 0) 1f else 0f) else (1 / (1 + exp(-0.00368208 * centipawns))).toFloat()
}

class EngineLine(val score: Score, val moves: List<String>)

/** @param lines the best first */
class Analysis(val position: Position, val depth: Int, val lines: List<EngineLine>)

/** One of the engine's "info" rows: the number of the line, its depth and the line itself; null for other rows. */
fun readInfo(row: String, whiteToMove: Boolean): Triple<Int, Int, EngineLine>? {
    val words = row.split(' ')
    if (words[0] != "info" || "pv" !in words || "lowerbound" in words || "upperbound" in words) return null
    fun after(word: String, by: Int = 1) = words.getOrNull(words.indexOf(word) + by)
    val sign = if (whiteToMove) 1 else -1 // the engine speaks for the side to move
    val value = sign * (after("score", 2)?.toIntOrNull() ?: return null)
    val score = if (after("score") == "mate") Score(0, value) else Score(value)
    val number = if ("multipv" in words) after("multipv")!!.toInt() else 1
    return Triple(number, after("depth")!!.toInt(), EngineLine(score, words.drop(words.indexOf("pv") + 1)))
}

/**
 * Stockfish, running as a separate program that is spoken to in text (the UCI protocol).
 * @param tables the folder with endgame tables, with which it knows the result of any position with up to 4 pieces
 */
class Engine(private val program: File, private val tables: () -> File? = { null }) {
    private class Running(val process: Process, val output: Channel<String>) {
        fun send(command: String) = process.outputStream.run {
            write("$command\n".toByteArray())
            flush()
        }

        suspend fun until(word: String): String {
            while (true) {
                val row = output.receiveCatching().getOrNull() ?: throw IOException("The engine stopped.")
                if (row.startsWith(word)) return row
            }
        }
    }

    private val turn = Mutex()
    @Volatile private var running: Running? = null

    private suspend fun start(): Running {
        running?.takeIf { it.process.isAlive }?.let { return it }
        val process = ProcessBuilder(program.path).redirectErrorStream(true).start()
        val output = Channel<String>(Channel.UNLIMITED)
        thread(name = "engine", isDaemon = true) {
            try {
                process.inputStream.bufferedReader().forEachLine { output.trySend(it) }
            } catch (_: IOException) {
                // Closed while reading: the same as its end
            }
            output.close()
        }
        return Running(process, output).also {
            running = it
            it.send("uci")
            it.until("uciok")
            it.send("setoption name Threads value 2")
            it.send("setoption name Hash value 64")
            tables()?.let { folder -> it.send("setoption name SyzygyPath value ${folder.path}") }
        }
    }

    /**
     * Better and better answers, until the engine has thought for long enough or the collector stops.
     * Throws an [IOException] if the engine can't run.
     * @param moves played since [start]; knowing them, the engine avoids repeating positions
     */
    fun analyse(
        start: Position, lines: Int = 3, millis: Int = MILLIS, moves: List<String> = emptyList(),
    ): Flow<Analysis> = flow {
        val position = moves.fold(start) { position, move -> position.play(move) }
        turn.withLock {
            val engine = start()
            engine.send("setoption name MultiPV value $lines")
            engine.send("position fen ${start.fen} moves ${moves.joinToString(" ")}")
            engine.send("go depth $DEPTH movetime $millis")
            var thinking = true
            try {
                val found = sortedMapOf<Int, EngineLine>()
                while (true) {
                    val row = engine.output.receiveCatching().getOrNull() ?: throw IOException("The engine stopped.")
                    if (row.startsWith("bestmove")) {
                        thinking = false
                        break
                    }
                    val (number, depth, line) = readInfo(row, position.whiteToMove) ?: continue
                    found[number] = line
                    emit(Analysis(position, depth, found.values.toList()))
                }
            } finally {
                // Its last answer must not be taken for one about the next position
                if (thinking && engine.process.isAlive) withContext(NonCancellable) {
                    try {
                        engine.send("stop")
                        engine.until("bestmove")
                    } catch (_: IOException) {
                        // It has ended, and is started again when needed
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Its opinion after a short time. The position must have moves. */
    suspend fun think(start: Position, millis: Int, moves: List<String> = emptyList()): Analysis =
        analyse(start, lines = 1, millis, moves).lastOrNull() ?: throw IOException("The engine gave no answer.")

    fun close() {
        running?.process?.destroy()
        running = null
    }

    private companion object {
        const val DEPTH = 26
        const val MILLIS = 20_000 // then it rests, to save the battery
    }
}
