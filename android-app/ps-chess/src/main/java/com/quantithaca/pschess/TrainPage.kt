package com.quantithaca.pschess

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** As 2:59, rounded up. */
fun clock(millis: Long): String = ((millis + 999) / 1000).let { "${it / 60}:${"${it % 60}".padStart(2, '0')}" }

val WRONG = Color(0xFFFF8A80)

@Composable
fun TrainPage(model: Model, book: Book) {
    val opening = model.opening
    val run = model.run
    when {
        opening == null -> OpeningList(model, book, onPick = model::train)
        run == null -> SetupPage(model, book, opening)
        run.phase == Run.Phase.OVER -> ResultPage(model, run)
        else -> RunPage(model, run)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupPage(model: Model, book: Book, opening: Opening) {
    BackHandler { model.chooseOther() }
    val drills = remember(opening, model.white, model.played, model.fromMoveOne) { model.currentDrills }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(opening.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(written(opening.root), Modifier.padding(vertical = 4.dp), fontSize = 15.sp)
            Detail("${lines(drills.size)}, ${drills.count(model.progress::learned)} learned")
            Heading("Play as")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(model.white, { model.white = true }, { Text("White") })
                FilterChip(!model.white, { model.white = false }, { Text("Black") })
            }
            Heading("Lines")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(model.played, { model.played = true }, { Text("Most played") })
                FilterChip(!model.played, { model.played = false }, { Text("Named variations") })
            }
            Detail(
                if (model.played) "What strong players choose, against the likely replies. Other common moves count as right too."
                else "Every variation that has a name, also rare and dubious ones.",
            )
            Heading("Mode")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (mode in Mode.entries) FilterChip(model.mode == mode, { model.mode = mode }, { Text(mode.label) })
            }
            Detail(model.mode.explanation)
            if (model.best > 0) Text("Best score: ${model.best}", Modifier.padding(top = 8.dp))
            Row(
                Modifier.fillMaxWidth().clickable { model.fromMoveOne = !model.fromMoveOne }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Start every line from move 1", Modifier.weight(1f))
                Switch(model.fromMoveOne, { model.fromMoveOne = it })
            }
            if (drills.isEmpty()) Detail(
                if (model.played) "Strong players hardly play this, so there are no lines from games. Try the named variations."
                else "There is nothing to play for this side.",
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { model.start(drills) }, enabled = drills.isNotEmpty()) { Text("Start") }
                OutlinedButton(onClick = { model.explore(opening.root, model.white) }) { Text("Explore") }
                TextButton(onClick = model::chooseOther) { Text("Other opening") }
            }
        }
        val variations = remember(opening) { book.variations(opening) }
        if (variations.isNotEmpty()) {
            Heading("Or train one variation", Modifier.padding(horizontal = 16.dp))
            for (variation in variations) {
                OpeningRow(variation.name.removePrefix(opening.name).trimStart(':', ',', ' '), "${variation.lines.size} named") {
                    model.train(variation)
                }
            }
        }
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 16.dp, bottom = 4.dp), fontWeight = FontWeight.SemiBold)

@Composable
private fun RunPage(model: Model, run: Run) {
    val waiting = run.waiting
    val drill = run.drill
    BackHandler { if (waiting && run.viewed > 0) run.view(run.viewed - 1) else model.stop() }
    val atMistake = run.phase == Run.Phase.MISTAKE && (!waiting || run.viewed == run.ply)
    val expected = run.expected
    val shown = atMistake || run.phase == Run.Phase.PLAYER && run.guided
    BoardAndPanel(
        board = { modifier ->
            BoardView(
                run.shown.position, drill.white,
                if (waiting) drill.line.moves.getOrNull(run.viewed - 1) else run.lastMove, modifier,
                arrows = if (shown && expected != null) listOf(expected) else emptyList(),
                mistake = atMistake,
                onMove = if (run.phase != Run.Phase.PLAYER) null else { move ->
                    model.answer(if (expected?.take(4) == move.take(4)) expected else move)
                },
            )
        },
        fixed = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                if (run.mode.seconds != null) Figure("Time", clock(run.millisLeft))
                if (run.mode == Mode.LEARN) {
                    Figure("From memory", "${run.score}")
                    Figure("To go", "${run.toGo}")
                } else {
                    Figure("Score", "${run.score}")
                    Figure("Mistakes", "${run.mistakes} of 3", if (run.mistakes > 0) WRONG else Color.White)
                }
            }
            if (waiting) {
                Row(Modifier.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconAction(R.drawable.ic_start, "Start", run.viewed > 0) { run.view(0) }
                    IconAction(R.drawable.ic_back, "Back", run.viewed > 0) { run.view(run.viewed - 1) }
                    IconAction(R.drawable.ic_forward, "Forward", run.viewed < drill.line.moves.size) { run.view(run.viewed + 1) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = model::nextLine) { Text("Continue") }
                }
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Detail("Play as ${if (drill.white) "White" else "Black"}")
            Text(run.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (waiting) MoveList(drill.line.moves, run.viewed, run::view)
            else Text(remember(drill, run.ply) { written(drill.line.moves.take(run.ply)) }, Modifier.padding(vertical = 4.dp), fontSize = 14.sp)
            Text(
                run.message, Modifier.heightIn(min = 44.dp),
                color = if (run.failedNow) WRONG else MaterialTheme.colorScheme.primary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (waiting) {
                    // The run stays as it is on the Train tab
                    OutlinedButton(onClick = { model.explore(drill.line.moves, drill.white, run.viewed) }) { Text("Explore") }
                } else if (run.mode == Mode.LEARN) {
                    OutlinedButton(onClick = model::showMove, enabled = run.phase == Run.Phase.PLAYER && !run.guided) { Text("Show move") }
                }
                OutlinedButton(onClick = model::endRun) { Text("Stop") }
            }
        }
    }
}

@Composable
fun Figure(label: String, value: String, color: Color = Color.White) {
    Column {
        Detail(label)
        Text(value, color = color, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultPage(model: Model, run: Run) {
    BackHandler { model.stop() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(run.ending, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Detail(model.opening?.name.orEmpty(), Modifier.padding(bottom = 12.dp))
            Figure(if (run.mode == Mode.LEARN) "Lines from memory" else "Score", "${run.score}")
            if (model.newBest) Text("New best score", color = MaterialTheme.colorScheme.primary)
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (run.missed.isNotEmpty()) {
                    Button(onClick = { model.start(run.missed.toList(), Mode.LEARN) }) { Text("Practise missed lines") }
                }
                OutlinedButton(onClick = { model.start() }) { Text("Go again") }
                TextButton(onClick = model::stop) { Text("Settings") }
            }
        }
        if (run.missed.isNotEmpty()) {
            Heading("Missed lines", Modifier.padding(horizontal = 16.dp))
            for (drill in run.missed) OpeningRow("${drill.line.name}\n${written(drill.line.moves)}", "View") { model.explore(drill.line.moves, drill.white) }
        }
    }
}
