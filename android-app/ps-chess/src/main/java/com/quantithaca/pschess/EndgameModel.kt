package com.quantithaca.pschess

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** A position in which the user moves both sides. [changed] is called whenever another position is shown. */
class FreePlay(
    val start: Position, moves: List<String>, ply: Int,
    val name: String, whiteBelow: Boolean, val material: Material?, val from: Tab, private val changed: () -> Unit,
) {
    var moves by mutableStateOf(moves)
        private set
    var ply by mutableIntStateOf(ply)
        private set
    var whiteBelow by mutableStateOf(whiteBelow)
    var analysis by mutableStateOf<Analysis?>(null)
    var problem by mutableStateOf("")
    val position: Position get() = moves.take(ply).fold(start) { position, move -> position.play(move) }

    fun play(move: String) {
        if (moves.getOrNull(ply) != move) moves = moves.take(ply) + move
        goTo(ply + 1)
    }

    fun goTo(ply: Int) {
        this.ply = ply.coerceIn(0, moves.size)
        changed()
    }
}

/** State of the endgames: what is open under Explore (lessons, free play) and under Train (exercises, rush). */
class Endgames(private val scope: CoroutineScope, private val progress: Progress, private val engine: () -> Engine) {
    var lessons by mutableStateOf(emptyList<Lesson>())

    var tab by mutableStateOf(Tab.EXPLORE)

    // Explore: positions to move around in

    var free by mutableStateOf<FreePlay?>(null)
        private set
    private var thinking: Job? = null

    fun explore(start: Position, moves: List<String>, ply: Int, name: String, whiteBelow: Boolean, material: Material? = null) {
        val free = FreePlay(start, moves, ply, name, whiteBelow, material, tab, ::examine)
        this.free = free
        tab = Tab.EXPLORE
        examine()
    }

    fun exploreRandom(material: Material) =
        explore(material.position(whiteToMove = true, Random), emptyList(), 0, material.label, true, material)

    fun closeFree() {
        thinking?.cancel()
        if (free?.from == Tab.TRAIN) tab = Tab.TRAIN // back to the exercise
        free = null
    }

    /** Leaves the page that is open, whatever moves have been made there; null on the first page of each tab. */
    val leave: (() -> Unit)?
        get() = if (tab == Tab.EXPLORE) when {
            free != null -> ::closeFree
            lesson != null -> ({ open(null) })
            choosingToExplore -> ({ choosingToExplore = false })
            else -> null
        } else when {
            practice != null || preparing -> ::closePractice
            rush != null -> if (rush?.phase == Rush.Phase.OVER) ::closeRush else ::endRush
            choosingRush -> ({ choosingRush = false })
            drilled != null -> ({ drilled = null })
            choosing -> ({ choosing = false })
            else -> null
        }

    /** Finds the result of every move. */
    private fun examine() {
        thinking?.cancel()
        val free = free ?: return
        val position = free.position
        free.analysis = null
        free.problem = ""
        if (position.moves.isEmpty() || position.tooLittleLeft) return
        thinking = scope.launch {
            try {
                engine().analyse(position, lines = position.moves.size, millis = 3000).conflate().collect {
                    if (it.lines.size == position.moves.size) free.analysis = it
                    delay(200)
                }
            } catch (e: IOException) {
                Log.w("Endgames", e)
                free.problem = "The engine stopped or can't run on this device. (${e.message})"
            }
        }
    }

    // Explore: lessons

    var lesson by mutableStateOf<Lesson?>(null)
        private set

    var page by mutableIntStateOf(0)
        private set

    /** How many of the page's moves are shown. */
    var step by mutableIntStateOf(0)

    fun open(lesson: Lesson?) {
        this.lesson = lesson
        goTo(0)
    }

    fun goTo(page: Int) {
        this.page = page
        step = 0
    }

    /** The list of pieces for random positions, under Explore and under Train. */
    var choosingToExplore by mutableStateOf(false)
    var choosing by mutableStateOf(false)

    // Train: exercises

    /** The lesson whose exercises are listed. */
    var drilled by mutableStateOf<Lesson?>(null)

    fun train(lesson: Lesson) {
        closePractice()
        closeRush()
        choosingRush = false
        choosing = false
        drilled = lesson
        tab = Tab.TRAIN
    }

    var practice by mutableStateOf<Practice?>(null)
        private set
    var practiceName by mutableStateOf("")
        private set
    var preparing by mutableStateOf(false)
        private set
    var problem by mutableStateOf("")
        private set
    private var job: Job? = null
    private var following: () -> Unit = {}

    // The numbers of the store are read again whenever a practice ends
    private var changes by mutableIntStateOf(0)
    private fun state(exercise: Exercise) = changes.let { progress.streak(exercise.key) }
    fun solved(exercise: Exercise) = state(exercise) == SOLVED
    fun failed(exercise: Exercise) = state(exercise) == FAILED

    fun practise(lesson: Lesson, exercise: Exercise) {
        start(exercise, lesson.title)
        following = {
            val next = lesson.exercises.getOrNull(lesson.exercises.indexOf(exercise) + 1)
            if (next != null) practise(lesson, next) else closePractice()
        }
    }

    /** One of the easiest unsolved exercises of all lessons, or any if there are none left. */
    fun practiseMixed() {
        val all = lessons.flatMap { lesson -> lesson.exercises.map { lesson to it } }.filter { it.second != practice?.exercise }
        val (lesson, exercise) = all.filterNot { solved(it.second) }
            .let { left -> left.filter { it.second.level == left.minOf { (_, exercise) -> exercise.level } } }.ifEmpty { all }.random()
        start(exercise, lesson.title)
        following = ::practiseMixed
    }

    fun practiseRandom(material: Material) {
        practice = null
        preparing = true
        problem = ""
        run {
            val exercise = material.exercise { engine().think(it, 60).lines.first().score }
            start(exercise, material.label)
            following = { practiseRandom(material) }
        }
    }

    private fun start(exercise: Exercise, name: String) {
        practiceName = name
        preparing = false
        problem = ""
        val practice = Practice(exercise) { position, moves ->
            engine().think(position, 600, moves).also { delay(150) }
        }
        this.practice = practice
        run { practice.begin() }
    }

    fun answer(move: String) {
        val practice = practice ?: return
        run {
            practice.play(move)
            record(practice)
        }
    }

    fun showMove() {
        val practice = practice ?: return
        run {
            practice.showMove()
            record(practice)
        }
    }

    fun takeBack() {
        val practice = practice ?: return
        practice.takeBack()
        record(practice)
    }

    /** Opens the position under Explore; the exercise stays as it is under Train. */
    fun explorePractice() {
        val practice = practice ?: return
        practice.explored()
        record(practice)
        val ply = if (practice.stopped) practice.viewed else practice.moves.size
        explore(practice.exercise.start, practice.moves, ply, practiceName, practice.exercise.white)
    }

    /** The latest attempt counts. */
    private fun record(practice: Practice) {
        val state = if (practice.failed) FAILED else if (practice.phase == Practice.Phase.SOLVED) SOLVED else return
        progress.setStreak(practice.exercise.key, state)
        changes++
    }

    fun again() {
        val practice = practice ?: return
        start(practice.exercise, practiceName)
    }

    fun next() = following()

    fun closePractice() {
        job?.cancel()
        practice = null
        preparing = false
        problem = ""
    }

    // Rush

    var puzzles by mutableStateOf(emptyList<Puzzle>())
    var choosingRush by mutableStateOf(false)
    var rush by mutableStateOf<Rush?>(null)
        private set
    var newBest by mutableStateOf(false)
        private set
    private var clock: Job? = null
    private var turn: Job? = null

    /** The clock waits while the app isn't visible. */
    var inFront = true

    private fun key(mode: Mode) = "endgame-rush:$mode"
    fun best(mode: Mode) = progress.best(key(mode))

    fun startRush(mode: Mode) {
        closeRush()
        choosingRush = true // where closing it leads back to
        newBest = false
        val rush = Rush(puzzles, mode)
        this.rush = rush
        if (mode.seconds != null) clock = scope.launch {
            var last = System.nanoTime()
            while (rush.phase != Rush.Phase.OVER) {
                delay(100)
                val now = System.nanoTime()
                if (inFront) rush.tick((now - last) / 1_000_000)
                last = now
            }
            finished(rush)
        }
    }

    fun answerRush(move: String) {
        val rush = rush ?: return
        rush.play(move)
        if (rush.waiting) return
        turn = scope.launch {
            delay(rush.pause)
            nextPuzzle()
        }
    }

    fun nextPuzzle() {
        val rush = rush ?: return
        rush.proceed()
        if (rush.phase == Rush.Phase.OVER) finished(rush)
    }

    /** Stops early, but still counts. */
    fun endRush() {
        val rush = rush ?: return
        turn?.cancel()
        rush.end("Stopped")
        finished(rush)
    }

    private fun finished(rush: Rush) {
        if (rush.score > best(rush.mode)) {
            progress.setBest(key(rush.mode), rush.score)
            newBest = true
        }
    }

    fun closeRush() {
        turn?.cancel()
        clock?.cancel()
        rush = null
    }

    /** A missed position against the engine; closing it leads back to the result. */
    fun playOut(puzzle: Puzzle) {
        start(puzzle.exercise, "From the rush")
        following = ::closePractice
    }

    private fun run(work: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            try {
                work()
            } catch (e: IOException) {
                Log.w("Endgames", e)
                preparing = false
                problem = "The engine stopped or can't run on this device. (${e.message})"
            }
        }
    }

    private companion object {
        const val FAILED = 1
        const val SOLVED = 2
    }
}
