package com.quantithaca.pschess

import java.text.Normalizer

/** One named opening: its ECO code, name and moves from the start. */
class Line(val eco: String, val name: String, val moves: List<String>)

/**
 * A position in the book. Different move orders that lead to the same position share one node.
 * @param games how many games of strong players went on from here
 */
class Node(val games: Int) {
    /** The first way found to get here; none for the start. */
    internal var parent: Edge? = null
    var line: Line? = null

    /** The book's moves from here, the most played first. */
    val next = LinkedHashMap<String, Edge>()
    val edges: Collection<Edge> get() = next.values
    val position: Position by lazy { parent?.let { it.from.position.play(it.move) } ?: Position.START }

    /** What strong players choose most, if there are enough games to say so. */
    val main: Edge? get() = edges.firstOrNull()?.takeIf { it.common }
}

/** A book move, with the results of the games that went this way. */
class Edge(val move: String, val from: Node, val to: Node, val games: Int, val whiteWins: Int, val draws: Int) {
    val blackWins: Int get() = games - whiteWins - draws
    val san: String by lazy { from.position.san(move) }

    /** The part of the games that chose this move. */
    val share: Double get() = if (from.games == 0) 0.0 else games.toDouble() / from.games

    /** Enough games for the numbers to mean something. The others are here because they have a name. */
    val common: Boolean get() = games >= 100
}

/** An opening to choose: "Family", "Family: Variation", "Family: Variation, Subvariation"... */
class Opening(val name: String, val parent: String?) {
    val lines = mutableListOf<Line>()
    internal val searchText = fold(name)

    /** The moves that define it: its own shortest entry, or else what all its lines share. */
    val root: List<String> by lazy {
        lines.filter { it.name == name }.minByOrNull { it.moves.size }?.moves
            ?: lines.map { it.moves }.reduce { a, b -> a.zip(b).takeWhile { (x, y) -> x == y }.map { it.first } }
    }

    /** White for the Ruy Lopez, Black for the Sicilian: the side whose move defines the opening. */
    val whitesOpening: Boolean get() = root.size % 2 == 1
}

/** @param start the starting position, from which all others can be reached */
class Book(val lines: List<Line>, val start: Node) {
    val openings = LinkedHashMap<String, Opening>()

    init {
        for (line in lines) {
            node(line.moves)!!.line = line
            var parent: String? = null
            for (name in levels(line.name)) {
                openings.getOrPut(name) { Opening(name, parent) }.lines += line
                parent = name
            }
        }
    }

    /** The position after these moves, or null if they leave the book. */
    fun node(moves: List<String>): Node? = moves.fold(start as Node?) { node, move -> node?.next?.get(move)?.to }

    /** The last named opening on the way. */
    fun named(moves: List<String>): Line? {
        var node = start
        var line: Line? = null
        for (move in moves) {
            node = node.next[move]?.to ?: break
            line = node.line ?: line
        }
        return line
    }

    /** All words must occur, in any order; accents and apostrophes don't matter. Without words: the families. */
    fun search(text: String): List<Opening> {
        val words = fold(text).split(' ', ',', ':').filter { it.isNotEmpty() }
        return openings.values
            .filter { if (words.isEmpty()) it.parent == null else words.all { word -> word in it.searchText } }
            .sortedByDescending { it.lines.size }
    }

    fun variations(of: Opening): List<Opening> =
        openings.values.filter { it.parent == of.name }.sortedByDescending { it.lines.size }

    companion object {
        /** @param openings,games the files written by the scripts in tools/, which describe them */
        fun parse(openings: String, games: String): Book {
            val rows = games.lineSequence().filter { it.isNotEmpty() }.map { it.split(' ') }.toList()
            val nodes = rows.map { Node(it[0].toInt()) }
            rows.forEachIndexed { id, row ->
                for (i in 1 until row.size step 5) {
                    val to = nodes[row[i + 1].toInt()]
                    val edge = Edge(row[i], nodes[id], to, row[i + 2].toInt(), row[i + 3].toInt(), row[i + 4].toInt())
                    nodes[id].next[edge.move] = edge
                    if (to !== nodes[0] && to.parent == null) to.parent = edge
                }
            }
            val lines = openings.lineSequence().filter { it.isNotEmpty() }.map { row ->
                val (eco, name, moves) = row.split('\t')
                Line(eco, name, moves.split(' '))
            }.toList()
            return Book(lines, nodes[0])
        }

        private fun levels(name: String): List<String> {
            val family = name.substringBefore(": ")
            if (family == name) return listOf(name)
            val parts = name.substringAfter(": ").split(", ")
            return listOf(family) + parts.indices.map { "$family: ${parts.take(it + 1).joinToString(", ")}" }
        }
    }
}

private val ACCENTS = Regex("\\p{M}")
private fun fold(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").replace("'", "").replace("’", "").lowercase()

/** The moves as players write them. */
fun sans(moves: List<String>, start: Position = Position.START): List<String> {
    var position = start
    return moves.map { move -> position.san(move).also { position = position.play(move) } }
}

/**
 * The same with numbers: "1. e4", "e5", or "3… a6" when starting with Black's move.
 * @param ply how many moves were played before [start]
 */
fun numbered(moves: List<String>, start: Position = Position.START, ply: Int = if (start.whiteToMove) 0 else 1): List<String> =
    sans(moves, start).mapIndexed { i, san ->
        val number = (ply + i) / 2 + 1
        if ((ply + i) % 2 == 0) "$number. $san" else if (i == 0) "$number… $san" else san
    }

/** "1. e4 e5 2. Nf3" */
fun written(moves: List<String>, start: Position = Position.START, ply: Int = if (start.whiteToMove) 0 else 1): String =
    numbered(moves, start, ply).joinToString(" ")
