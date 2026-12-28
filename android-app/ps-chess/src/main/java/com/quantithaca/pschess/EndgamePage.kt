package com.quantithaca.pschess

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The lessons, and positions to try things out. */
@Composable
fun EndgameLessons(model: Endgames) {
    val list = rememberLazyListState() // here, so that it survives visiting a lesson
    val free = model.free
    val lesson = model.lesson
    when {
        free != null -> EndgameExplorePage(model, free)
        lesson != null -> LessonPageView(model, lesson, lesson.pages[model.page])
        model.choosingToExplore -> MaterialList({ model.choosingToExplore = false }, model::exploreRandom)
        else -> LazyColumn(state = list) {
            item { OpeningRow("Try out a random position", "Choose the pieces") { model.choosingToExplore = true } }
            for ((section, lessons) in model.lessons.groupBy { it.section }) {
                item { Heading(section, Modifier.padding(horizontal = 16.dp)) }
                items(lessons) { lesson ->
                    OpeningRow(lesson.title, "${lesson.pages.size} position${if (lesson.pages.size == 1) "" else "s"}") { model.open(lesson) }
                }
            }
        }
    }
}

/** Exercises against the engine, and the rush. */
@Composable
fun EndgameTraining(model: Endgames) {
    val list = rememberLazyListState()
    val practice = model.practice
    val rush = model.rush
    val lesson = model.drilled
    val exercises = remember(lesson) { LazyListState() }
    when {
        practice != null -> PracticePage(model, practice)
        model.preparing -> {
            BackHandler { model.closePractice() }
            Detail("Looking for a position…", Modifier.padding(16.dp))
        }
        rush != null -> RushPage(model, rush)
        model.choosingRush -> RushChoice(model)
        lesson != null -> ExerciseList(model, lesson, exercises)
        model.choosing -> MaterialList({ model.choosing = false }, model::practiseRandom)
        else -> LazyColumn(state = list) {
            item { OpeningRow("Rush", "Find the only move") { model.choosingRush = true } }
            item {
                val all = model.lessons.flatMap { it.exercises }
                OpeningRow("Mixed exercises", "${all.count(model::solved)} of ${all.size} solved", model::practiseMixed)
            }
            item { OpeningRow("Random positions", "Choose the pieces") { model.choosing = true } }
            for ((section, lessons) in model.lessons.groupBy { it.section }) {
                item { Heading(section, Modifier.padding(horizontal = 16.dp)) }
                items(lessons) { lesson ->
                    OpeningRow(lesson.title, "${lesson.exercises.count(model::solved)} of ${lesson.exercises.size}") { model.drilled = lesson }
                }
            }
        }
    }
}

@Composable
private fun MaterialList(onBack: () -> Unit, onPick: (Material) -> Unit) {
    BackHandler(onBack = onBack)
    LazyColumn {
        item { Heading("Random position with", Modifier.padding(horizontal = 16.dp)) }
        items(Material.entries) { OpeningRow(it.label, "") { onPick(it) } }
    }
}

@Composable
fun StepButtons(viewed: Int, size: Int, view: (Int) -> Unit) {
    IconAction(R.drawable.ic_start, "Start", viewed > 0) { view(0) }
    IconAction(R.drawable.ic_back, "Back", viewed > 0) { view(viewed - 1) }
    IconAction(R.drawable.ic_forward, "Forward", viewed < size) { view(viewed + 1) }
}

@Composable
private fun LessonPageView(model: Endgames, lesson: Lesson, page: LessonPage) {
    BackHandler { if (model.step > 0) model.step-- else model.open(null) }
    val position = page.moves.take(model.step).fold(page.start) { position, move -> position.play(move) }
    val start = model.step == 0
    BoardAndPanel(
        board = { modifier ->
            BoardView(
                position, whiteBelow = page.result != "Black wins", page.moves.getOrNull(model.step - 1), modifier,
                arrows = if (start) page.arrows else emptyList(), marks = page.marks,
                // Moving a piece leaves the lesson's line and shows the result of every move
                onMove = { move ->
                    model.explore(page.start, page.moves.take(model.step) + move, model.step + 1, lesson.title, page.result != "Black wins")
                },
            )
        },
        fixed = {
            Row(Modifier.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page.moves.isNotEmpty()) StepButtons(model.step, page.moves.size) { model.step = it }
                Spacer(Modifier.weight(1f))
                if (model.page > 0) {
                    OutlinedButton(onClick = { model.goTo(model.page - 1) }, Modifier.padding(end = 8.dp)) { Text("Previous") }
                }
                if (model.page + 1 < lesson.pages.size) Button(onClick = { model.goTo(model.page + 1) }) { Text("Next") }
                else Button(onClick = { model.train(lesson) }) { Text("Train") }
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(lesson.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Detail("${model.page + 1} of ${lesson.pages.size} · ${if (page.start.whiteToMove) "White" else "Black"} to move · ${page.result}")
            for (paragraph in page.text.lines()) Text(paragraph, Modifier.padding(top = 8.dp), fontSize = 15.sp)
        }
        if (page.moves.isNotEmpty()) MoveList(page.moves, model.step, { model.step = it }, page.start)
        OutlinedButton(
            onClick = { model.explore(page.start, page.moves, model.step, lesson.title, page.result != "Black wins") },
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) { Text("Try out moves") }
    }
}

@Composable
private fun ExerciseList(model: Endgames, lesson: Lesson, list: LazyListState) {
    BackHandler { model.drilled = null }
    LazyColumn(state = list) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text(lesson.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Detail("${lesson.summary}\nYou play against the engine. It tells you at once if a move gives away the result.")
            }
        }
        for ((level, exercises) in lesson.exercises.groupBy { it.level }) {
            item { Heading(listOf("Easy", "Medium", "Hard")[level], Modifier.padding(horizontal = 16.dp)) }
            items(exercises) { exercise ->
                val state = if (model.solved(exercise)) "Solved" else if (model.failed(exercise)) "Failed" else "New"
                OpeningRow(
                    "${lesson.exercises.indexOf(exercise) + 1}. ${exercise.title}",
                    if (exercise.mateIn > 0) "Mate in ${exercise.mateIn} · $state" else state,
                ) { model.practise(lesson, exercise) }
            }
        }
        item {
            OutlinedButton(
                onClick = {
                    model.closeFree()
                    model.open(lesson)
                    model.tab = Tab.EXPLORE
                },
                Modifier.padding(16.dp),
            ) { Text("Read the lesson") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PracticePage(model: Endgames, practice: Practice) {
    val exercise = practice.exercise
    val phase = practice.phase
    BackHandler { if (practice.stopped && practice.viewed > 0) practice.view(practice.viewed - 1) else model.closePractice() }
    BoardAndPanel(
        board = { modifier ->
            BoardView(
                practice.shown, exercise.white, practice.lastMove, modifier,
                arrows = listOfNotNull(practice.hint),
                mistake = phase == Practice.Phase.SLIPPED && practice.viewed == practice.moves.size,
                onMove = if (phase == Practice.Phase.PLAYER) model::answer else null,
            )
        },
        fixed = {
            Row(Modifier.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (practice.stopped) StepButtons(practice.viewed, practice.moves.size, practice::view)
                Spacer(Modifier.weight(1f))
                when (phase) {
                    Practice.Phase.SLIPPED -> Button(onClick = model::takeBack) { Text("Take back") }
                    Practice.Phase.SOLVED -> Button(onClick = model::next) { Text("Next") }
                    else -> {
                        val myTurn = phase == Practice.Phase.PLAYER
                        OutlinedButton(onClick = model::takeBack, Modifier.padding(end = 8.dp), enabled = myTurn && practice.ownMoves > 0) {
                            Text("Take back")
                        }
                        OutlinedButton(onClick = model::showMove, enabled = myTurn) { Text("Show move") }
                    }
                }
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(exercise.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            val moves = practice.ownMoves
            Detail(
                model.practiceName + when {
                    exercise.goal == Goal.DRAW -> " · $moves of ${Practice.HOLD} moves held"
                    moves == 1 -> " · 1 move"
                    else -> " · $moves moves"
                },
            )
            Text(
                model.problem.ifEmpty {
                    val end = when {
                        !practice.failed -> if (phase == Practice.Phase.SOLVED) "Solved!" else ""
                        phase == Practice.Phase.SOLVED -> "But this attempt is marked as failed. Start again to solve it."
                        else -> "Marked as failed. You can still play on."
                    }
                    "${practice.message} $end".trim()
                },
                Modifier.padding(vertical = 8.dp),
                color = if (practice.failed || model.problem.isNotEmpty()) WRONG else MaterialTheme.colorScheme.primary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (phase == Practice.Phase.SLIPPED) OutlinedButton(onClick = model::showMove) { Text("Show move") }
                OutlinedButton(onClick = model::explorePractice, enabled = phase != Practice.Phase.THINKING) { Text("Explore") }
                OutlinedButton(onClick = model::again) { Text("Start again") }
                if (phase != Practice.Phase.SOLVED) OutlinedButton(onClick = model::next) { Text("Skip") }
            }
        }
        if (!practice.failed && !practice.stopped) {
            Detail("Take back, Show move and Explore mark this attempt as failed.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (practice.stopped) MoveList(practice.moves, practice.viewed, practice::view, exercise.start)
    }
}
