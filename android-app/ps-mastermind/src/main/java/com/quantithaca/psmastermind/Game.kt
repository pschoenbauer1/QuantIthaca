package com.quantithaca.psmastermind

import kotlin.random.Random

const val CODE_LENGTH = 4
const val MAX_GUESSES = 10

enum class Peg(val label: String, val argb: Long) {
    RED("Red", 0xFFE53935),
    GREEN("Green", 0xFF43A047),
    BLUE("Blue", 0xFF1E88E5),
    YELLOW("Yellow", 0xFFFDD835),
    ORANGE("Orange", 0xFFFB8C00),
    PURPLE("Purple", 0xFF8E24AA),
}

/** [black]: right colour in the right place. [white]: right colour in the wrong place. */
data class Score(val black: Int, val white: Int)

fun score(secret: List<Peg>, guess: List<Peg>): Score {
    val black = secret.zip(guess).count { (s, g) -> s == g }
    val total = Peg.entries.sumOf { peg -> minOf(secret.count { it == peg }, guess.count { it == peg }) }
    return Score(black, total - black)
}

/** One game; every move returns a new one. The next colour goes into the hole [selected], null once the row is full. */
data class Game(
    val secret: List<Peg>,
    val guesses: List<List<Peg>> = emptyList(),
    val current: List<Peg?> = EMPTY,
    val selected: Int? = current.indexOf(null).takeIf { it >= 0 },
) {
    val won get() = guesses.lastOrNull() == secret
    val over get() = won || guesses.size >= MAX_GUESSES
    val canGuess get() = !over && null !in current

    /** Puts [peg] in the selected hole and selects the next empty one, starting again from the left. */
    fun place(peg: Peg): Game {
        if (over || selected == null) return this
        val row = with(selected, peg)
        return copy(current = row, selected = (1..CODE_LENGTH).map { (selected + it) % CODE_LENGTH }.find { row[it] == null })
    }

    /** Selects [hole], or empties it if it is already selected. */
    fun tap(hole: Int) = when {
        over -> this
        hole == selected -> copy(current = with(hole, null))
        else -> copy(selected = hole)
    }

    fun guess() = if (canGuess) Game(secret, guesses + listOf(current.filterNotNull())) else this

    private fun with(hole: Int, peg: Peg?) = current.toMutableList().also { it[hole] = peg }

    /** The secret, the current row and the guesses as colour numbers, such as `0123 4-1- 0011 2345`. */
    fun encode() = (listOf(secret, current) + guesses).joinToString(" ") { row ->
        row.joinToString("") { it?.ordinal?.toString() ?: "-" }
    }

    companion object {
        private val EMPTY: List<Peg?> = List(CODE_LENGTH) { null }

        fun start(duplicates: Boolean, random: Random = Random.Default) = Game(
            if (duplicates) List(CODE_LENGTH) { Peg.entries.random(random) }
            else Peg.entries.shuffled(random).take(CODE_LENGTH),
        )

        /** Null if [text] isn't a stored game. */
        fun decode(text: String): Game? {
            val rows = text.split(" ").map { row -> row.map { Peg.entries.getOrNull(it.digitToIntOrNull() ?: -1) } }
            if (rows.size !in 2..MAX_GUESSES + 2 || rows.any { it.size != CODE_LENGTH }) return null
            val full = rows.filterIndexed { i, _ -> i != 1 }.map { it.filterNotNull() }
            if (full.any { it.size != CODE_LENGTH }) return null
            return Game(full.first(), full.drop(1), rows[1])
        }
    }
}
