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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The choice of rushes, with the best scores. */
@Composable
fun RushChoice(model: Endgames) {
    BackHandler { model.choosingRush = false }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(16.dp)) {
            Text("Endgame rush", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Detail("In each position only one move wins, or holds the draw. Find it, and go on to the next. Three mistakes and it's over.")
        }
        for (mode in Mode.entries.filter { it != Mode.LEARN }) {
            val best = model.best(mode)
            OpeningRow(mode.label, if (best > 0) "Best score $best" else "") { model.startRush(mode) }
        }
    }
}

@Composable
fun RushPage(model: Endgames, rush: Rush) {
    if (rush.phase == Rush.Phase.OVER) return RushResult(model, rush)
    BackHandler { model.endRush() }
    val exercise = rush.puzzle.exercise
    val mistake = rush.phase == Rush.Phase.MISTAKE
    BoardAndPanel(
        board = { modifier ->
            BoardView(
                rush.shown, exercise.white, rush.puzzle.solution.takeIf { rush.phase == Rush.Phase.RIGHT }, modifier,
                arrows = if (mistake) listOf(rush.puzzle.solution) else emptyList(), mistake = mistake,
                onMove = if (rush.phase == Rush.Phase.PLAYER) model::answerRush else null,
            )
        },
        fixed = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (rush.mode.seconds != null) Figure("Time", clock(rush.millisLeft))
                Figure("Score", "${rush.score}")
                Figure("Mistakes", "${rush.missed.size} of 3", if (rush.missed.isNotEmpty()) WRONG else Color.White)
                Spacer(Modifier.weight(1f))
                if (rush.waiting) Button(onClick = model::nextPuzzle) { Text("Continue") }
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(exercise.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            val san = exercise.start.san(rush.puzzle.solution)
            Text(
                when (rush.phase) {
                    Rush.Phase.RIGHT -> "Correct"
                    Rush.Phase.MISTAKE -> if (exercise.goal == Goal.WIN) "Only $san wins." else "Only $san holds."
                    else -> ""
                },
                Modifier.padding(vertical = 8.dp), color = if (mistake) WRONG else MaterialTheme.colorScheme.primary,
            )
            OutlinedButton(onClick = model::endRush) { Text("Stop") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RushResult(model: Endgames, rush: Rush) {
    BackHandler { model.closeRush() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(rush.ending, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Detail("Endgame rush, ${rush.mode.label}", Modifier.padding(bottom = 12.dp))
            Figure("Score", "${rush.score}")
            if (model.newBest) Text("New best score", color = MaterialTheme.colorScheme.primary)
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { model.startRush(rush.mode) }) { Text("Go again") }
                TextButton(onClick = model::closeRush) { Text("Done") }
            }
        }
        if (rush.missed.isNotEmpty()) {
            Heading("Play out what you missed", Modifier.padding(horizontal = 16.dp))
            rush.missed.forEachIndexed { i, puzzle ->
                OpeningRow("${i + 1}. ${puzzle.exercise.title}", "Only ${puzzle.exercise.start.san(puzzle.solution)}") {
                    model.playOut(puzzle)
                }
            }
        }
    }
}
