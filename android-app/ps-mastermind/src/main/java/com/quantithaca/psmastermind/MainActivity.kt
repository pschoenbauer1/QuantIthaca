package com.quantithaca.psmastermind

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    val model: Model by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { MastermindApp(model) }
    }
}

@Composable
fun MastermindApp(model: Model) {
    val colors = darkColorScheme(primary = Color(0xFFFFCA28), onPrimary = Color.Black)
    MaterialTheme(colorScheme = colors) {
        Surface(color = Color.Black, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (maxWidth > maxHeight) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Board(model, Modifier.weight(1f).fillMaxHeight())
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Header(model)
                            Spacer(Modifier.weight(1f))
                            Controls(model)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Header(model)
                        Board(model, Modifier.weight(1f).fillMaxWidth())
                        Controls(model)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(model: Model) {
    // The kind of game to start once confirmed: with duplicate colours or without
    var asking by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // Only a game that has begun and isn't over can be lost
    fun start(duplicates: Boolean) {
        if (model.game.guesses.isEmpty() || model.game.over) model.newGame(duplicates) else asking = duplicates
    }
    Column {
        Row {
            Text("Mastermind", Modifier.alignByBaseline(), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (model.duplicates) "duplicate colors" else "no duplicate colors",
                Modifier.alignByBaseline().padding(start = 12.dp), color = Color.Gray, fontSize = 14.sp,
            )
        }
        Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
            val padding = PaddingValues(horizontal = 12.dp)
            OutlinedButton({ start(false) }, contentPadding = padding) { Text("New game", maxLines = 1) }
            OutlinedButton({ start(true) }, Modifier.weight(1f), contentPadding = padding) {
                Text("New game (duplicate colors)", maxLines = 1)
            }
        }
    }
    asking?.let { duplicates -> AlertDialog(
        onDismissRequest = { asking = null },
        title = { Text(if (duplicates) "Start a new game with duplicate colors?" else "Start a new game?") },
        text = { Text("Current progress will be lost.") },
        confirmButton = { TextButton({ asking = null; model.newGame(duplicates) }) { Text("Start over") } },
        dismissButton = { TextButton({ asking = null }) { Text("Cancel") } },
    ) }
}

/** All rows, from the first guess at the top; they share the height, so nothing scrolls. */
@Composable
private fun Board(model: Model, modifier: Modifier) {
    val game = model.game
    Column(modifier, Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        for (row in 0 until MAX_GUESSES) {
            val active = row == game.guesses.size && !game.over
            Row(
                Modifier.weight(1f, fill = false).heightIn(max = 56.dp).widthIn(max = 400.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (active) Color(0xFF2A2A2A) else Color.Transparent)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${row + 1}", Modifier.width(28.dp), color = Color.Gray, fontSize = 14.sp)
                val guess = game.guesses.getOrNull(row)
                for (hole in 0 until CODE_LENGTH) {
                    val peg = if (active) game.current[hole] else guess?.get(hole)
                    val name = "Row ${row + 1}, hole ${hole + 1}: ${peg?.label ?: "empty"}"
                    val selected = active && hole == game.selected
                    val tap = if (active) Modifier.selectable(selected) { model.play(game.tap(hole)) } else Modifier
                    Box(Modifier.weight(1f).fillMaxHeight().then(tap), Alignment.Center) {
                        Dot(peg, Modifier.fillMaxHeight().semantics { contentDescription = name }, selected)
                    }
                }
                Box(Modifier.width(56.dp).fillMaxHeight(), Alignment.CenterEnd) {
                    if (guess != null) Marks(score(game.secret, guess))
                }
            }
        }
    }
}

@Composable
private fun Dot(peg: Peg?, modifier: Modifier, selected: Boolean = false) {
    val ring = MaterialTheme.colorScheme.primary
    Canvas(modifier.aspectRatio(1f).padding(4.dp)) {
        if (peg != null) drawCircle(Color(peg.argb))
        else drawCircle(Color(0xFF555555), radius = size.minDimension * 0.2f, style = Stroke(1.5.dp.toPx()))
        if (selected) drawCircle(ring, radius = size.minDimension / 2 + 1.dp.toPx(), style = Stroke(2.5.dp.toPx()))
    }
}

/** The score as pegs in a square: black ones first, then white. */
@Composable
private fun Marks(score: Score) {
    val name = "${score.black} black, ${score.white} white"
    Canvas(
        Modifier.fillMaxHeight().padding(vertical = 4.dp).aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp)).background(Color(0xFF757575)).semantics { contentDescription = name },
    ) {
        for (i in 0 until CODE_LENGTH) {
            val center = Offset(size.width * (0.28f + 0.44f * (i % 2)), size.height * (0.28f + 0.44f * (i / 2)))
            when {
                i < score.black -> drawCircle(Color.Black, size.width * 0.17f, center)
                i < score.black + score.white -> drawCircle(Color.White, size.width * 0.17f, center)
                else -> drawCircle(Color(0xFF5E5E5E), size.width * 0.06f, center)
            }
        }
    }
}

@Composable
private fun Controls(model: Model) {
    val game = model.game
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (game.over) {
            val count = game.guesses.size
            Text(
                if (game.won) "Cracked it in $count ${if (count == 1) "guess" else "guesses"}!"
                else "Out of guesses. The code was:",
                Modifier.padding(top = 8.dp), fontSize = 18.sp, textAlign = TextAlign.Center,
            )
            Row(Modifier.widthIn(max = 260.dp).padding(vertical = 8.dp)) {
                game.secret.forEachIndexed { i, peg ->
                    val name = "Code, hole ${i + 1}: ${peg.label}"
                    Dot(peg, Modifier.weight(1f).semantics { contentDescription = name })
                }
            }
            Button({ model.newGame(model.duplicates) }, Modifier.widthIn(max = 400.dp).fillMaxWidth()) { Text("Play again") }
        } else {
            Row(Modifier.widthIn(max = 400.dp).padding(vertical = 8.dp)) {
                for (peg in Peg.entries) {
                    Dot(
                        peg,
                        Modifier.weight(1f).clip(RoundedCornerShape(50))
                            .clickable(role = Role.Button) { model.play(model.game.place(peg)) }
                            .semantics { contentDescription = peg.label },
                    )
                }
            }
            Button(
                { model.play(model.game.guess()) }, Modifier.widthIn(max = 400.dp).fillMaxWidth(),
                enabled = game.canGuess,
            ) { Text("Guess") }
        }
    }
}
