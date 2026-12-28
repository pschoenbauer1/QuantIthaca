package com.quantithaca.pschess

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

enum class Mode(val label: String, val seconds: Int?, val explanation: String) {
    LEARN("Learn", null, "No clock. New lines are shown with arrows, then you play them from memory."),
    THREE("3 min", 180, "As many lines as you can in 3 minutes. Three mistakes and it's over."),
    FIVE("5 min", 300, "As many lines as you can in 5 minutes. Three mistakes and it's over."),
    SURVIVAL("Survival", null, "No clock. Three mistakes and it's over."),
}

/** What is remembered between runs. */
interface Progress {
    /** How often in a row the line was played without a mistake. */
    fun streak(line: String): Int
    fun setStreak(line: String, streak: Int)
    fun best(run: String): Int
    fun setBest(run: String, score: Int)
}

/**
 * A line to play as one side. The first [start] moves are already on the board.
 * @param chance for lines from real games: how likely the opponent goes this way. Null for named variations.
 * @param fixed so many moves define the opening; after them, other common moves are fine too
 */
data class Drill(val line: Line, val white: Boolean, val start: Int, val chance: Double? = null, val fixed: Int = 0) {
    val key = (if (white) "white:" else "black:") + line.moves.joinToString("")
    val ownMoves = (start until line.moves.size).count(::isOwn)
    fun isOwn(ply: Int): Boolean = (ply % 2 == 0) == white
}

fun Progress.learned(drill: Drill): Boolean = streak(drill.key) >= 2

private fun List<String>.startsWith(other: List<String>) = size >= other.size && subList(0, other.size) == other

/** @param fromMoveOne start every line at move 1 instead of where the opening begins */
fun drills(opening: Opening, white: Boolean, fromMoveOne: Boolean): List<Drill> {
    // An entry is left out if a longer one of the same name continues it
    val lines = opening.lines.filter { line ->
        opening.lines.none { it.name == line.name && it.moves.size > line.moves.size && it.moves.startsWith(line.moves) }
    }
    val root = opening.root
    val drills = lines.map { Drill(it, white, if (!fromMoveOne && it.moves.startsWith(root)) root.size else 0) }
    // Nothing to play after the opening's own moves: practise those
    return drills.filter { it.ownMoves > 0 }
        .ifEmpty { lines.map { Drill(it, white, 0) }.filter { it.ownMoves > 0 } }
}

private const val OWN_MOVES = 6 // the length of lines from real games
private const val LIKELY = 0.05 // opponent's moves at least this common are practised...
private const val WORTHWHILE = 0.01 // ...unless the whole line is rarer than this
private const val GOOD = 0.15 // the player's own moves at least this common are accepted

/** Lines as strong players play them: always their first choice for the player, all likely replies for the opponent. */
fun playedDrills(book: Book, opening: Opening, white: Boolean, fromMoveOne: Boolean): List<Drill> = buildList {
    val root = opening.root
    fun isOwn(moves: List<String>) = (moves.size % 2 == 0) == white
    fun explore(node: Node, moves: List<String>, own: Int, chance: Double) {
        val main = node.main
        if (own == OWN_MOVES || main == null) {
            // An opponent's move at the end has no answer
            val line = if (moves.size > root.size && isOwn(moves)) moves.dropLast(1) else moves
            val named = book.named(line) ?: return
            val drill = Drill(Line(named.eco, named.name, line), white, if (fromMoveOne) 0 else root.size, chance, root.size)
            if (own > 0) add(drill)
        } else if (isOwn(moves)) {
            explore(main.to, moves + main.move, own + 1, chance)
        } else {
            node.edges.filter { it.common && it.share >= LIKELY && chance * it.share >= WORTHWHILE }.ifEmpty { listOf(main) }
                .forEach { explore(it.to, moves + it.move, own, chance * it.share) }
        }
    }
    explore(book.node(root)!!, root, 0, 1.0)
}.distinctBy { it.line.moves }

fun percent(share: Double): String = if (share < 0.01) "<1%" else "${(share * 100).roundToInt()}%"

/**
 * A training session. Whoever shows it calls [proceed] while it isn't the player's turn: after [pause], or
 * when the player wants to go on if it is [waiting].
 */
class Run(
    private val book: Book,
    private val drills: List<Drill>,
    val mode: Mode,
    private val progress: Progress,
    private val random: Random = Random.Default,
) {
    enum class Phase { OPPONENT, PLAYER, MISTAKE, DONE, OVER }

    private val queue = ArrayDeque(shuffled())
    var drill by mutableStateOf(queue.removeFirst())
        private set
    var node by mutableStateOf(book.start)
        private set
    var ply by mutableIntStateOf(0)
        private set
    var phase by mutableStateOf(Phase.OPPONENT)
        private set
    var message by mutableStateOf("")
        private set
    var score by mutableIntStateOf(0)
        private set
    var mistakes by mutableIntStateOf(0)
        private set

    /** Whether the right move is shown as an arrow. */
    var guided by mutableStateOf(false)
        private set
    var millisLeft by mutableLongStateOf((mode.seconds ?: 0) * 1000L)
        private set

    /** Why it ended. */
    var ending = ""
        private set
    val missed = LinkedHashSet<Drill>()
    private var failed = false
    private var warned = false

    val toGo: Int get() = queue.size + if (phase == Phase.DONE) 0 else 1
    val expected: String? get() = drill.line.moves.getOrNull(ply)
    val lastMove: String? get() = drill.line.moves.getOrNull(ply - 1)
    val failedNow: Boolean get() = failed && phase != Phase.OVER

    /** Without a clock, a finished line stays on the board to look through. */
    val waiting: Boolean get() = mode.seconds == null && (phase == Phase.DONE || phase == Phase.MISTAKE)

    /** How many of the line's moves are on the board: while [waiting] the player can go through all of them. */
    var viewed by mutableIntStateOf(0)
        private set
    val shown: Node get() = if (waiting) book.node(drill.line.moves.take(viewed))!! else node

    fun view(ply: Int) {
        if (waiting) viewed = ply.coerceIn(0, drill.line.moves.size)
    }

    val pause: Long
        get() = when (phase) {
            Phase.OPPONENT -> if (ply == drill.start) 500 else 300
            Phase.MISTAKE -> 1600
            Phase.DONE -> 400
            else -> 0
        }

    init {
        begin()
    }

    /**
     * Lines not yet learned first. Named ones go mostly from short to long; those from games start with the
     * likeliest when learning, and are drawn by their likelihood in a rush.
     */
    private fun shuffled(): List<Drill> = drills
        .map { drill ->
            val learned = progress.learned(drill)
            drill to when {
                drill.chance == null -> drill.ownMoves + random.nextDouble() * 3 + if (learned) 4 else 0
                mode == Mode.LEARN -> (if (learned) 1 else 0) - drill.chance
                else -> -ln(1 - random.nextDouble()) / sqrt(drill.chance) * if (learned) 3 else 1
            }
        }
        .sortedBy { it.second }.map { it.first }

    /** The opening to show; for lines from games as far as it has been reached. */
    val title: String
        get() = (if (drill.chance == null) null else book.named(drill.line.moves.take(maxOf(ply, drill.fixed))))?.name ?: drill.line.name

    private fun begin() {
        node = drill.line.moves.take(drill.start).fold(book.start) { node, move -> node.next.getValue(move).to }
        ply = drill.start
        failed = false
        warned = false
        guided = mode == Mode.LEARN && progress.streak(drill.key) == 0
        message = ""
        phase = if (drill.isOwn(ply)) Phase.PLAYER else Phase.OPPONENT
    }

    /** Goes on after the opponent's thinking time, a shown mistake or a finished line. */
    fun proceed() {
        when (phase) {
            Phase.OPPONENT -> advance()
            Phase.MISTAKE -> if (mistakes >= 3) end("Three mistakes") else nextDrill()
            Phase.DONE -> nextDrill()
            else -> {}
        }
    }

    /** The player's move; [move] must be legal. */
    fun play(move: String) {
        if (phase != Phase.PLAYER) return
        if (move == expected) return advance()
        if (drill.chance != null && ply >= drill.fixed) return playOther(move)
        // Some openings have several lines under one name: follow the one being played
        val played = drill.line.moves.take(ply) + move
        val twin = drills.find { drill.chance == null && it.line.name == drill.line.name && it.line.moves.startsWith(played) }
        if (twin != null) {
            queue.remove(twin)
            queue.add(minOf(3, queue.size), drill)
            drill = twin
            return advance()
        }
        val book = node.next[move]
        if (book != null && !warned) {
            warned = true
            val name = book.to.line?.name?.takeIf { it != drill.line.name }
            message = "${book.san} is a book move${if (name == null) "" else " ($name)"}, but not in this line. Try again."
            return
        }
        mistake()
    }

    /** In a line from real games, a move other than the most played one. */
    private fun playOther(move: String) {
        val edge = node.next[move]
        if (edge == null || !edge.common || edge.share < GOOD) return mistake()
        if (mode == Mode.LEARN) {
            message = "${edge.san} is good too (${percent(edge.share)} play it), but this line goes another way. Try again."
            return
        }
        // Go on from there, with the most played moves
        var moves = drill.line.moves.take(ply) + move
        var end = edge.to
        while (moves.size < drill.line.moves.size) {
            val main = end.main ?: break
            moves = moves + main.move
            end = main.to
        }
        if (!drill.isOwn(moves.size - 1)) moves = moves.dropLast(1)
        val named = book.named(moves) ?: drill.line
        drill = drill.copy(line = Line(named.eco, named.name, moves))
        advance()
    }

    /** Gives up on the current move, which counts as a mistake. */
    fun showMove() {
        if (phase == Phase.PLAYER) mistake()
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

    private fun advance() {
        node = node.next.getValue(expected!!).to
        ply++
        warned = false
        message = ""
        phase = when {
            ply == drill.line.moves.size -> Phase.DONE
            drill.isOwn(ply) -> Phase.PLAYER
            else -> Phase.OPPONENT
        }
        if (phase == Phase.DONE) finish()
    }

    private fun finish() {
        viewed = ply
        if (!failed) progress.setStreak(drill.key, progress.streak(drill.key) + 1)
        if (failed || guided) {
            // Seen, but not yet played from memory: comes back soon
            queue.add(minOf(3, queue.size), drill)
            message = "This line will come back."
        } else {
            score++
            message = "Correct"
        }
    }

    private fun mistake() {
        val edge = node.next.getValue(expected!!)
        val san = edge.san + if (drill.chance == null) "" else " (${percent(edge.share)} play it)"
        if (!failed) {
            failed = true
            missed += drill
            progress.setStreak(drill.key, 0)
        }
        if (mode == Mode.LEARN) {
            guided = true
            message = "The move is $san. Play it to go on."
        } else {
            mistakes++
            message = "The move was $san."
            viewed = ply
            phase = Phase.MISTAKE
        }
    }

    private fun nextDrill() {
        if (queue.isEmpty()) {
            if (mode == Mode.LEARN) return end("All lines played")
            queue += shuffled()
        }
        drill = queue.removeFirst()
        begin()
    }
}
