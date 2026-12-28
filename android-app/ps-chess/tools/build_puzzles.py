"""Makes src/main/assets/puzzles.txt: endgame positions in which exactly one move wins, or holds the draw.

    uv run --no-project --with chess python android-app/ps-chess/tools/build_puzzles.py

The endgame tables make the answers certain. Each row: difficulty from 0 to 9, win or draw, the move, the position.
"""

import random
from pathlib import Path

import chess
import chess.syzygy

ASSETS = Path(__file__).resolve().parents[1] / "src/main/assets"
EACH = 90  # positions for each combination and result

# White's pieces, Black's, and whether White wins or Black holds
KINDS = [
    ("KP", "k", "win"), ("KP", "k", "draw"), ("KP", "kp", "win"), ("KP", "kp", "draw"),
    ("KR", "kp", "win"), ("KR", "kp", "draw"), ("KQ", "kp", "win"),
    ("KR", "kb", "draw"), ("KR", "kn", "draw"), ("KBP", "k", "win"), ("KPP", "k", "win"),
]


def outcome(tables: chess.syzygy.Tablebase, board: chess.Board) -> int:
    """1 if the side to move wins, 0 for a draw, -1 if it loses."""
    if board.is_checkmate():
        return -1
    if board.is_stalemate() or board.is_insufficient_material():
        return 0
    wdl = tables.probe_wdl(board)
    return (wdl == 2) - (wdl == -2)


def random_board(rng: random.Random, white: str, black: str, turn: bool) -> chess.Board:
    board = chess.Board(None)
    board.turn = turn
    for symbol in white + black:
        rows = range(1, 7) if symbol in "Pp" else range(8)
        if symbol == "p" and white in ("KR", "KQ"):
            rows = range(1, 4 if white == "KR" else 2)  # only far advanced pawns are interesting there
        free = [s for s in chess.SQUARES if chess.square_rank(s) in rows and board.piece_at(s) is None]
        board.set_piece_at(rng.choice(free), chess.Piece.from_symbol(symbol))
    return board


def only_move(tables: chess.syzygy.Tablebase, board: chess.Board, wanted: int) -> chess.Move | None:
    found = None
    for move in board.legal_moves:
        board.push(move)
        good = -outcome(tables, board) >= wanted
        board.pop()
        if good:
            if found:
                return None
            found = move
    return found


def main() -> None:
    rng = random.Random(7)
    rows, seen = [], set()
    with chess.syzygy.open_tablebase(str(ASSETS / "syzygy")) as tables:
        for white, black, goal in KINDS:
            some = []
            for _ in range(400_000):
                board = random_board(rng, white, black, turn=goal == "win")
                if not board.is_valid() or board.is_check() or board.epd() in seen:
                    continue
                # Not too easy: a real choice, and the answer doesn't take or promote anything
                if board.legal_moves.count() < 4 or outcome(tables, board) != (goal == "win"):
                    continue
                move = only_move(tables, board, wanted=1 if goal == "win" else 0)
                if move is None or board.is_capture(move) or move.promotion:
                    continue
                seen.add(board.epd())
                # Hard if the end is far away; for draws, if there are many ways to go wrong
                hard = abs(tables.probe_dtz(board)) if goal == "win" else board.legal_moves.count()
                some.append((hard, board, move))
                if len(some) == EACH:
                    break
            some.sort(key=lambda entry: entry[0])
            for i, (_, board, move) in enumerate(some):
                if rng.random() < 0.5:  # colours the other way round
                    board = board.mirror()
                    move = chess.Move(chess.square_mirror(move.from_square), chess.square_mirror(move.to_square))
                rows.append(f"{i * 10 // len(some)} {goal} {move.uci()} {board.board_fen()} {'w' if board.turn else 'b'}\n")
            print(f"{white} against {black}, {goal}: {len(some)}", some[len(some) // 2][1].fen() if some else "")
    (ASSETS / "puzzles.txt").write_text("".join(rows), encoding="utf-8", newline="\n")
    print(f"{len(rows)} positions")


if __name__ == "__main__":
    main()
