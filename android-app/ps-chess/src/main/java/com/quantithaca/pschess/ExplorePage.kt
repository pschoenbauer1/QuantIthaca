package com.quantithaca.pschess

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ExplorePage(model: Model, book: Book) {
    if (model.searching) {
        BackHandler { model.searching = false }
        OpeningList(model, book, typeAtOnce = true) { model.explore(it.root, it.whitesOpening) }
        return
    }
    // The phone's back button takes back a move; at the starting position it leaves the app
    BackHandler(enabled = model.ply > 0) { model.goTo(model.ply - 1) }
    val now = model.explored
    val edges = now.node?.edges.orEmpty().toList()
    val analysis = model.analysis?.takeIf { it.position == now.position }
    BoardAndPanel(
        board = { modifier ->
            BoardView(
                now.position, model.whiteBelow, now.lastMove,
                if (model.engineOn) modifier.evaluationBar(analysis?.lines?.first()?.score, model.whiteBelow) else modifier,
                engineMove = analysis?.lines?.first()?.moves?.first(),
                arrows = edges.filter { it.share >= 0.05 }.ifEmpty { edges }.take(4).map { it.move },
            ) { move ->
                // Of the promotions, prefer the one in the book
                model.play(edges.find { it.move.take(4) == move.take(4) }?.move ?: move)
            }
        },
        fixed = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(R.drawable.ic_start, "Start", model.ply > 0) { model.goTo(0) }
                IconAction(R.drawable.ic_back, "Back", model.ply > 0) { model.goTo(model.ply - 1) }
                IconAction(R.drawable.ic_forward, "Forward", model.canGoForward) { model.forward() }
                IconAction(R.drawable.ic_flip, "Flip board") { model.whiteBelow = !model.whiteBelow }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        model.searchText = ""
                        model.searching = true
                    },
                    Modifier.padding(end = 16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp), tint = LocalContentColor.current)
                    Text("Search", Modifier.padding(start = 6.dp))
                }
            }
        },
    ) {
        EngineRows(model, now.position, analysis)
        val line = now.line
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line?.name ?: "Starting position", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Detail(if (now.node == null) "Out of book" else listOfNotNull(line?.eco, games(now.node.games)).joinToString(" · "))
            }
            if (line != null) {
                Spacer(Modifier.width(8.dp))
                Button(onClick = { model.train(book.openings.getValue(line.name)) }) { Text("Train") }
            }
        }
        if (model.moves.isNotEmpty()) MoveList(model.moves, model.ply, model::goTo)
        when {
            now.node == null -> Detail("This position isn't in the opening book.", Modifier.padding(16.dp))
            edges.isEmpty() -> Detail("End of the book line.", Modifier.padding(16.dp))
            else -> {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
                    Detail("Next moves", Modifier.weight(1f))
                    Detail("Played")
                }
                val number = "${model.ply / 2 + 1}" + if (now.position.whiteToMove) ". " else "… "
                for (edge in edges) {
                    Row(
                        Modifier.fillMaxWidth().clickable { model.play(edge.move) }.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(number + edge.san, Modifier.width(88.dp), fontWeight = FontWeight.SemiBold)
                        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            edge.to.line?.let { Text(it.name, fontSize = 14.sp) }
                            if (edge.common) Results(edge)
                        }
                        Text(if (edge.common) percent(edge.share) else "rare", fontSize = 14.sp)
                    }
                    HorizontalDivider(color = Color.DarkGray)
                }
            }
        }
    }
}

private val BAR = 12.dp

/** A bar left of the board: the more of it is white, the better for White. */
private fun Modifier.evaluationBar(score: Score?, whiteBelow: Boolean): Modifier = drawBehind {
    val bar = Size((BAR - 3.dp).toPx(), size.height)
    drawRect(Color(0xFF4A4A4A), size = bar)
    val white = bar.height * (score?.whiteShare ?: 0.5f)
    drawRect(Color(0xFFEEEEEE), Offset(0f, if (whiteBelow) bar.height - white else 0f), Size(bar.width, white))
    drawRect(Color(0xFFB58863), Offset(0f, bar.height / 2 - 1), Size(bar.width, 2f))
}.padding(start = BAR)

@Composable
private fun EngineRows(model: Model, position: Position, analysis: Analysis?) {
    Row(
        Modifier.fillMaxWidth().toggleable(model.engineOn, role = Role.Switch, onValueChange = model::switchEngine)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Engine", fontWeight = FontWeight.SemiBold)
        Detail(
            when {
                !model.engineOn -> ""
                position.moves.isEmpty() -> if (position.inCheck) "Checkmate" else "Stalemate"
                model.engineProblem.isNotEmpty() -> model.engineProblem
                analysis == null -> "Thinking…"
                else -> "Depth ${analysis.depth}"
            },
            Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        Switch(model.engineOn, onCheckedChange = null)
    }
    for (line in analysis?.lines.orEmpty()) {
        Row(
            Modifier.fillMaxWidth().clickable { model.play(line.moves.first()) }.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(line.score.text, Modifier.width(64.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                written(line.moves.take(8), position, model.ply), Modifier.weight(1f),
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    HorizontalDivider(Modifier.padding(top = 4.dp, bottom = 10.dp), color = Color.DarkGray)
}

private fun games(count: Int) = if (count < 100) "hardly any games" else "%,d games".format(count)

/** How often White won, nobody did, and Black won. */
@Composable
private fun Results(edge: Edge) {
    val parts = listOf(
        Triple(edge.whiteWins, Color(0xFFEEEEEE), Color.Black),
        Triple(edge.draws, Color(0xFF8A8A8A), Color.Black),
        Triple(edge.blackWins, Color(0xFF3A3A3A), Color.White),
    )
    val description = "White wins ${percent(edge.whiteWins.toDouble() / edge.games)}, draws " +
        "${percent(edge.draws.toDouble() / edge.games)}, Black wins ${percent(edge.blackWins.toDouble() / edge.games)}"
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)).clearAndSetSemantics { contentDescription = description }) {
        for ((count, background, color) in parts) {
            if (count == 0) continue
            val share = count.toDouble() / edge.games
            Text(
                if (share >= 0.12) percent(share) else "", Modifier.weight(share.toFloat()).background(background),
                color = color, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoveList(moves: List<String>, ply: Int, goTo: (Int) -> Unit, start: Position = Position.START) {
    val numbered = remember(moves, start) { numbered(moves, start) }
    FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
        numbered.forEachIndexed { i, text ->
            val current = i + 1 == ply
            Text(
                text,
                Modifier.alpha(if (i < ply) 1f else 0.5f).clip(RoundedCornerShape(4.dp))
                    .background(if (current) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { goTo(i + 1) }.padding(horizontal = 5.dp, vertical = 6.dp),
                color = if (current) Color.Black else Color.White, fontSize = 15.sp,
            )
        }
    }
}

/**
 * All families, or whatever matches the search.
 * @param typeAtOnce open the keyboard straight away
 */
@Composable
fun OpeningList(model: Model, book: Book, typeAtOnce: Boolean = false, onPick: (Opening) -> Unit) {
    val field = remember { FocusRequester() }
    if (typeAtOnce) LaunchedEffect(Unit) { field.requestFocus() }
    Column {
        OutlinedTextField(
            model.searchText, { model.searchText = it },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(field),
            placeholder = { Text("Search openings, e.g. Najdorf") }, singleLine = true,
        )
        val found = remember(model.searchText) { book.search(model.searchText) }
        if (found.isEmpty()) Detail("No opening matches.", Modifier.padding(16.dp))
        LazyColumn { items(found, key = { it.name }) { OpeningRow(it.name, lines(it.lines.size)) { onPick(it) } } }
    }
}

fun lines(count: Int): String = if (count == 1) "1 line" else "$count lines"

@Composable
fun OpeningRow(name: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f).padding(end = 8.dp))
        Detail(detail)
    }
}

@Composable
fun Detail(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = Color.LightGray, fontSize = 13.sp)

@Composable
fun IconAction(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(painterResource(icon), label, tint = LocalContentColor.current) }
}
