package com.quantithaca.pschess

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StoredProgress(context: Context) : Progress {
    private val store: SharedPreferences = context.getSharedPreferences("progress", Context.MODE_PRIVATE)
    override fun streak(line: String) = store.getInt(line, 0)
    override fun setStreak(line: String, streak: Int) = store.edit { putInt(line, streak) }
    override fun best(run: String) = store.getInt("best:$run", 0)
    override fun setBest(run: String, score: Int) = store.edit { putInt("best:$run", score) }
}

enum class Area(val label: String) { OPENINGS("Openings"), ENDGAMES("Endgames") }

/** Each area has both. */
enum class Tab(val label: String) { EXPLORE("Explore"), TRAIN("Train") }

/** The position being explored. [node] is null once the moves have left the book. */
class Explored(val position: Position, val node: Node?, val line: Line?, val lastMove: String?)

class Model(app: Application) : AndroidViewModel(app) {
    val progress: Progress = StoredProgress(app)
    val endgames = Endgames(viewModelScope, progress) { engine }
    var book by mutableStateOf<Book?>(null)
        private set
    var area by mutableStateOf(Area.OPENINGS)

    /** Of the openings; the endgames have their own. */
    var tab by mutableStateOf(Tab.EXPLORE)
    private var inFront by mutableStateOf(true)

    /** The list of openings, on top of the explore page. */
    var searching by mutableStateOf(false)
    var searchText by mutableStateOf("")

    init {
        viewModelScope.launch {
            book = withContext(Dispatchers.Default) {
                fun read(file: String) = app.assets.open(file).bufferedReader().use { it.readText() }
                val lessons = readLessons(read("endgames.txt"), read("exercises.txt"))
                val puzzles = readPuzzles(read("puzzles.txt"))
                withContext(Dispatchers.Main) {
                    endgames.lessons = lessons
                    endgames.puzzles = puzzles
                }
                Book.parse(read("openings.tsv"), read("games.txt"))
            }
        }
    }

    // Explore

    var moves by mutableStateOf(emptyList<String>())
        private set
    var ply by mutableIntStateOf(0)
        private set
    var whiteBelow by mutableStateOf(true)

    val explored: Explored by derivedStateOf {
        var position = Position.START
        var node = book?.start
        var line: Line? = null
        for (move in moves.take(ply)) {
            position = position.play(move)
            node = node?.next?.get(move)?.to
            line = node?.line ?: line
        }
        Explored(position, node, line, moves.getOrNull(ply - 1))
    }

    fun play(move: String) {
        if (moves.getOrNull(ply) != move) moves = moves.take(ply) + move
        ply++
    }

    fun goTo(ply: Int) {
        this.ply = ply.coerceIn(0, moves.size)
    }

    val canGoForward: Boolean get() = ply < moves.size || !explored.node?.edges.isNullOrEmpty()

    /** Along the current line, and at its end into the most common continuation. */
    fun forward() {
        if (ply < moves.size) ply++ else explored.node?.edges?.firstOrNull()?.let { play(it.move) }
    }

    /** @param ply how many of the moves to show; the others can be stepped through */
    fun explore(line: List<String>, whiteBelow: Boolean, ply: Int = line.size) {
        moves = line
        this.ply = ply
        this.whiteBelow = whiteBelow
        searching = false
        tab = Tab.EXPLORE
    }

    // Engine

    /** A test can put another build of the engine here. */
    var engine = Engine(File(app.applicationInfo.nativeLibraryDir, "libstockfish.so"), ::endgameTables)

    /** Copies the tables to where the engine can read them, once. */
    fun endgameTables(): File {
        val app = getApplication<Application>()
        val folder = File(app.filesDir, "syzygy")
        val names = app.assets.list("syzygy").orEmpty()
        if (folder.list()?.size != names.size) {
            val copy = File(app.filesDir, "syzygy-copy").apply { deleteRecursively(); mkdirs() }
            for (name in names) app.assets.open("syzygy/$name").use { from -> File(copy, name).outputStream().use(from::copyTo) }
            folder.deleteRecursively()
            copy.renameTo(folder)
        }
        return folder
    }
    private val settings = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var engineOn by mutableStateOf(settings.getBoolean("engine", false))
        private set
    var analysis by mutableStateOf<Analysis?>(null)
        private set
    var engineProblem by mutableStateOf("")
        private set

    var soundOn by mutableStateOf(settings.getBoolean("sound", true))
        private set

    fun switchSound() {
        soundOn = !soundOn
        settings.edit { putBoolean("sound", soundOn) }
    }

    fun switchEngine(on: Boolean) {
        engineOn = on
        settings.edit { putBoolean("engine", on) }
        if (!on) engine.close()
    }

    init {
        viewModelScope.launch {
            // Thinks only about what is on the screen
            snapshotFlow { explored.position.takeIf { engineOn && inFront && area == Area.OPENINGS && tab == Tab.EXPLORE && !searching } }
                .collectLatest { position ->
                    analysis = null
                    engineProblem = ""
                    if (position == null || position.moves.isEmpty()) return@collectLatest
                    try {
                        engine.analyse(position).conflate().collect {
                            analysis = it
                            delay(150) // it has many thoughts per second at first
                        }
                    } catch (e: IOException) {
                        Log.w("Engine", e)
                        if (engineOn) engineProblem = "The engine can't run on this device. (${e.message})"
                    }
                }
        }
    }

    override fun onCleared() = engine.close()

    // Train

    var opening by mutableStateOf<Opening?>(null)
        private set
    var white by mutableStateOf(true)
    var mode by mutableStateOf(Mode.LEARN)

    /** Lines from real games, rather than named variations. */
    var played by mutableStateOf(true)
    var fromMoveOne by mutableStateOf(false)
    var run by mutableStateOf<Run?>(null)
        private set
    var newBest by mutableStateOf(false)
        private set
    private var opponent: Job? = null
    private var clock: Job? = null

    fun train(opening: Opening) {
        stop()
        this.opening = opening
        white = opening.whitesOpening
        tab = Tab.TRAIN
    }

    fun chooseOther() {
        stop()
        opening = null
        searchText = ""
    }

    val currentDrills: List<Drill>
        get() {
            val book = book ?: return emptyList()
            val opening = opening ?: return emptyList()
            return if (played) playedDrills(book, opening, white, fromMoveOne) else drills(opening, white, fromMoveOne)
        }
    private val runKey: String get() = "${if (played) "played:" else ""}$mode:$white:$fromMoveOne:${opening?.name}"
    val best: Int get() = progress.best(runKey)

    fun start(drills: List<Drill> = currentDrills, mode: Mode = this.mode) {
        stop()
        val book = book ?: return
        if (drills.isEmpty()) return
        newBest = false
        val run = Run(book, drills, mode, progress)
        this.run = run
        goOn(run)
        if (mode.seconds != null) clock = viewModelScope.launch {
            var last = System.nanoTime()
            while (run.phase != Run.Phase.OVER) {
                delay(100)
                val now = System.nanoTime()
                if (inFront) run.tick((now - last) / 1_000_000)
                last = now
            }
            finished(run)
        }
    }

    fun answer(move: String) {
        val run = run ?: return
        run.play(move)
        goOn(run)
    }

    fun showMove() {
        val run = run ?: return
        run.showMove()
        goOn(run)
    }

    /** From a finished line to the next. */
    fun nextLine() {
        val run = run ?: return
        if (!run.waiting) return
        run.proceed()
        goOn(run)
    }

    private fun goOn(run: Run) {
        opponent?.cancel()
        opponent = viewModelScope.launch {
            while (run.phase != Run.Phase.PLAYER && run.phase != Run.Phase.OVER && !run.waiting) {
                delay(run.pause)
                run.proceed()
            }
            if (run.phase == Run.Phase.OVER) finished(run)
        }
    }

    /** Stops early, but still shows the result. */
    fun endRun() {
        val run = run ?: return
        opponent?.cancel()
        run.end("Stopped")
        finished(run)
    }

    private fun finished(run: Run) {
        if (run.mode != Mode.LEARN && run.score > progress.best(runKey)) {
            progress.setBest(runKey, run.score)
            newBest = true
        }
    }

    /** Back to the settings of the chosen opening. */
    fun stop() {
        opponent?.cancel()
        clock?.cancel()
        run = null
    }

    /** The clock waits while the app isn't visible. */
    fun visible(visible: Boolean) {
        inFront = visible
        endgames.inFront = visible
    }
}
