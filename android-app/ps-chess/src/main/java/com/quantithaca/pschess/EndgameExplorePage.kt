package com.quantithaca.pschess

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

private val GOOD = Color(0xFF81C784)

/** The result with best play, such as "White wins". */
fun resultOf(score: Score): String = when (verdict(score)) {
    1 -> "White wins"
    -1 -> "Black wins"
    else -> "Draw"
}

/** An endgame to move around in for both sides, with the result of every move. */
@Composable
fun EndgameExplorePage(model: Endgames, free: FreePlay) {
    BackHandler { if (free.ply > 0) free.goTo(free.ply - 1) else model.closeFree() }
    val position = free.position
    val lines = free.analysis?.takeIf { it.position == position }?.lines.orEmpty()
    BoardAndPanel(
        board = { modifier ->
            BoardView(
                position, free.whiteBelow, free.moves.getOrNull(free.ply - 1), modifier,
                engineMove = lines.firstOrNull()?.moves?.first(), onMove = free::play,
            )
        },
        fixed = {
            Row(Modifier.padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                StepButtons(free.ply, free.moves.size, free::goTo)
                IconAction(R.drawable.ic_flip, "Flip board") { free.whiteBelow = !free.whiteBelow }
                Spacer(Modifier.weight(1f))
                if (free.material != null) {
                    OutlinedButton(onClick = { model.exploreRandom(free.material) }) { Text("New position") }
                }
            }
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(free.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            val result = when {
                position.moves.isEmpty() -> if (position.inCheck) "Checkmate" else "Stalemate"
                position.tooLittleLeft -> "Draw"
                free.problem.isNotEmpty() -> free.problem
                lines.isEmpty() -> "Thinking…"
                else -> resultOf(lines.first().score)
            }
            Detail("${if (position.whiteToMove) "White" else "Black"} to move · $result")
        }
        if (free.moves.isNotEmpty()) MoveList(free.moves, free.ply, free::goTo, free.start)
        for (line in lines) {
            val move = line.moves.first()
            // Green keeps what the side to move can get at best, red gives it away
            val keeps = verdict(line.score) == verdict(lines.first().score)
            Row(
                Modifier.fillMaxWidth().clickable { free.play(move) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(position.san(move), Modifier.width(88.dp), fontWeight = FontWeight.SemiBold)
                Text(resultOf(line.score), Modifier.weight(1f), color = if (keeps) GOOD else WRONG, fontSize = 14.sp)
                line.score.mate?.let { Detail("mate in ${abs(it)}") }
            }
            HorizontalDivider(color = Color.DarkGray)
        }
    }
}
