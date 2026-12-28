package com.quantithaca.pschess

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val LIGHT = Color(0xFFF0D9B5)
private val DARK = Color(0xFFB58863)
private val LAST_MOVE = Color(0x779BC700)
private val SELECTED = Color(0x88148A3C)
private val MARK = Color(0x7A2E7DD7)
private val CHECK = Color(0x99FF2020)
private val ARROW = Color(0xCC15781B)
private val ENGINE_ARROW = Color(0xCC1565C0)

private val PIECES = mapOf(
    'P' to R.drawable.piece_white_pawn, 'p' to R.drawable.piece_black_pawn,
    'N' to R.drawable.piece_white_knight, 'n' to R.drawable.piece_black_knight,
    'B' to R.drawable.piece_white_bishop, 'b' to R.drawable.piece_black_bishop,
    'R' to R.drawable.piece_white_rook, 'r' to R.drawable.piece_black_rook,
    'Q' to R.drawable.piece_white_queen, 'q' to R.drawable.piece_black_queen,
    'K' to R.drawable.piece_white_king, 'k' to R.drawable.piece_black_king,
)

/** What the board remembers between positions, to slide pieces that weren't dragged. */
private class Shown(var position: Position, var dragged: Boolean = false)

/**
 * A chess board; pieces are moved by dragging, or by tapping the piece and then its destination.
 * @param arrows moves to point out, the strongest first
 * @param marks squares to point out
 * @param engineMove what the engine would play, as a blue arrow
 * @param mistake frames the board in red
 * @param onMove called with legal moves only; null when the board can't be used
 */
@Composable
fun BoardView(
    position: Position,
    whiteBelow: Boolean,
    lastMove: String?,
    modifier: Modifier = Modifier,
    arrows: List<String> = emptyList(),
    marks: List<Int> = emptyList(),
    engineMove: String? = null,
    mistake: Boolean = false,
    onMove: ((String) -> Unit)?,
) {
    val painters = PIECES.mapValues { painterResource(it.value) }
    // A painter keeps one cached image, so using it at two sizes in a frame would enlarge the held piece's twin too
    val heldPainters = PIECES.mapValues { painterResource(it.value) }
    val measurer = rememberTextMeasurer()
    var selected by remember(position) { mutableStateOf<Int?>(null) }
    var finger by remember(position) { mutableStateOf<Offset?>(null) }

    val shown = remember { Shown(position) }
    var captures by remember { mutableStateOf<Boolean?>(null) } // null if the last change wasn't a move
    val slides = remember(position) {
        val moved = lastMove != null && shown.position != position && shown.position.play(lastMove) == position
        captures = if (moved) shown.position.board.count { it != '.' } > position.board.count { it != '.' } else null
        val slide = moved && !shown.dragged
        shown.position = position
        shown.dragged = false
        slide
    }
    val slide = remember(position) { Animatable(if (slides) 0f else 1f) }
    LaunchedEffect(slide) { slide.animateTo(1f, tween(160)) }
    val sound by rememberUpdatedState(LocalMoveSound.current)
    LaunchedEffect(position) {
        val captured = captures ?: return@LaunchedEffect
        if (slides) delay(120) // when the piece arrives
        sound(captured)
    }

    val move by rememberUpdatedState(onMove)
    val usable = onMove != null
    val targets = remember(position, selected, usable) {
        val from = selected
        if (from == null || !usable) emptySet() else position.moves.filter { origin(it) == from }.map(::target).toSet()
    }

    Canvas(
        modifier.aspectRatio(1f).semantics { contentDescription = "Chess board" }
            .pointerInput(position, whiteBelow, usable) {
                if (!usable) return@pointerInput
                val cell = size.width / 8f
                fun at(offset: Offset): Int? {
                    val x = (offset.x / cell).toInt()
                    val y = (offset.y / cell).toInt()
                    if (offset.x < 0 || offset.y < 0 || x > 7 || y > 7) return null
                    return if (whiteBelow) x + 8 * (7 - y) else 7 - x + 8 * y
                }
                /** Of the four promotions this passes on the queen; the pages look for the one in the book. */
                fun tryMove(from: Int, to: Int?, dragged: Boolean): Boolean {
                    val found = position.moves.firstOrNull { origin(it) == from && target(it) == to } ?: return false
                    shown.dragged = dragged
                    selected = null
                    move?.invoke(found)
                    // The position may stay the same, if the move isn't accepted
                    shown.dragged = shown.dragged && shown.position === position
                    return true
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val square = at(down.position) ?: return@awaitEachGesture
                    val before = selected
                    if (before != null && before != square && tryMove(before, square, dragged = false)) return@awaitEachGesture
                    if (!position.own(square)) {
                        selected = null
                        return@awaitEachGesture
                    }
                    selected = square
                    var end = down.position
                    val finished = drag(down.id) {
                        it.consume()
                        end = it.position
                        if (finger != null || (end - down.position).getDistance() > viewConfiguration.touchSlop) finger = end
                    }
                    val dragged = finger != null
                    finger = null
                    val target = at(end)
                    if (finished && dragged && target != square) {
                        if (!tryMove(square, target, dragged = true)) selected = null
                    } else if (before == square) {
                        selected = null
                    }
                }
            },
    ) {
        val cell = size.width / 8
        fun corner(square: Int): Offset {
            val x = square % 8
            val y = square / 8
            return if (whiteBelow) Offset(x * cell, (7 - y) * cell) else Offset((7 - x) * cell, y * cell)
        }
        val square = Size(cell, cell)
        fun drawPiece(piece: Char, at: Offset) =
            translate(at.x, at.y) { with(painters.getValue(piece)) { draw(square) } }

        for (i in 0..63) drawRect(if ((i % 8 + i / 8) % 2 == 0) DARK else LIGHT, corner(i), square)
        for (i in marks) drawRect(MARK, corner(i), square)
        lastMove?.let { for (i in listOf(origin(it), target(it))) drawRect(LAST_MOVE, corner(i), square) }
        selected?.let { drawRect(SELECTED, corner(it), square) }
        if (position.inCheck) drawRect(CHECK, corner(position.king(position.whiteToMove)), square)

        // Coordinates along the left and bottom edges
        val style = TextStyle(fontSize = 9.sp)
        for (i in 0..7) {
            val row = if (whiteBelow) 7 - i else i
            val column = if (whiteBelow) i else 7 - i
            fun color(file: Int, rank: Int) = if ((file + rank) % 2 == 0) LIGHT else DARK
            drawText(measurer, "${row + 1}", Offset(cell * 0.05f, i * cell), style.copy(color = color(if (whiteBelow) 0 else 7, row)))
            val letter = measurer.measure("${'a' + column}", style)
            drawText(
                letter, color(column, if (whiteBelow) 0 else 7),
                Offset((i + 0.95f) * cell - letter.size.width, size.height - letter.size.height),
            )
        }

        val sliding = lastMove?.takeIf { slide.value < 1f }
        for (i in 0..63) {
            val piece = position.board[i]
            if (piece == '.' || sliding != null && i == target(sliding) || finger != null && i == selected) continue
            drawPiece(piece, corner(i))
        }
        for (i in targets) {
            val middle = corner(i) + Offset(cell / 2, cell / 2)
            if (position.board[i] == '.') drawCircle(SELECTED, cell * 0.14f, middle)
            else drawCircle(SELECTED, cell * 0.44f, middle, style = Stroke(cell * 0.08f))
        }
        if (sliding != null) {
            val from = corner(origin(sliding))
            drawPiece(position.board[target(sliding)], from + (corner(target(sliding)) - from) * slide.value)
        } else {
            arrows.forEachIndexed { rank, arrow ->
                val middle = Offset(cell / 2, cell / 2)
                drawArrow(
                    corner(origin(arrow)) + middle, corner(target(arrow)) + middle,
                    cell * if (rank == 0) 0.17f else 0.1f, if (rank == 0) ARROW else ARROW.copy(alpha = 0.5f),
                )
            }
            engineMove?.let {
                val middle = Offset(cell / 2, cell / 2)
                drawArrow(corner(origin(it)) + middle, corner(target(it)) + middle, cell * 0.12f, ENGINE_ARROW)
            }
        }
        val held = selected
        finger?.let {
            if (held == null) return@let
            // Larger and a little higher, to be seen around the finger
            translate(it.x - cell * 0.75f, it.y - cell * 1.15f) {
                with(heldPainters.getValue(position.board[held])) { draw(square * 1.5f) }
            }
        }
        if (mistake) drawRect(Color.Red, style = Stroke(cell * 0.12f))
    }
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, width: Float, color: Color) {
    val length = (to - from).getDistance()
    val along = (to - from) / length
    val across = Offset(-along.y, along.x)
    val neck = to - along * (width * 2.6f)
    val points = listOf(
        from + across * (width / 2), neck + across * (width / 2), neck + across * (width * 1.4f), to,
        neck - across * (width * 1.4f), neck - across * (width / 2), from - across * (width / 2),
    )
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(path, color)
}
