"""Makes src/main/assets/exercises.txt: a series of exercises for every endgame lesson, from easy to hard.

    uv run --no-project --with chess python android-app/ps-chess/tools/build_exercises.py <Stockfish for this computer> [lesson to remake]

The exercises written in endgames.txt are included. The others are random positions of the right kind. Up to 4 pieces
the endgame tables judge them, with more pieces Stockfish does. Difficulty is the number of moves to mate, or else
how often there are only one or two good moves when both sides play well.

Each row: level (0 easy, 1 medium, 2 hard), moves to mate or 0, then goal, side and position as in endgames.txt.
"""

import random
import sys
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
from pathlib import Path

import chess
import chess.engine
import chess.syzygy

ASSETS = Path(__file__).resolve().parents[1] / "src/main/assets"
PROGRAM = sys.argv[1]
TABLES = chess.syzygy.open_tablebase(str(ASSETS / "syzygy"))
WON = 250
A, B, C, D, E, F, G, H = range(8)


def rim(square: int) -> bool:
    return chess.square_file(square) in (0, 7) or chess.square_rank(square) in (0, 7)


class Tables:
    """Judges positions with up to 4 pieces."""

    def outcome(self, board: chess.Board) -> int:
        """1 if the side to move wins, 0 for a draw, -1 if it loses."""
        if board.is_checkmate():
            return -1
        if board.is_stalemate() or board.is_insufficient_material():
            return 0
        wdl = TABLES.probe_wdl(board)
        return (wdl == 2) - (wdl == -2)

    def distance(self, board: chess.Board) -> int:
        return 0 if board.is_checkmate() else abs(TABLES.probe_dtz(board))

    def moves(self, board: chess.Board) -> list[tuple[chess.Move, int, int]]:
        """(move, outcome for the side to move, distance), the best first."""
        found = []
        for move in board.legal_moves:
            board.push(move)
            outcome = -self.outcome(board)
            distance = self.distance(board) if outcome else 0
            board.pop()
            found.append((move, outcome, distance))
        return sorted(found, key=lambda m: (-m[1], m[2] * m[1]))


class Stockfish:
    """Judges larger positions."""

    def __init__(self, seconds: float) -> None:
        self.engine = chess.engine.SimpleEngine.popen_uci(PROGRAM)
        self.engine.configure({"SyzygyPath": str(ASSETS / "syzygy"), "Hash": 64})
        self.seconds = seconds

    def outcome(self, board: chess.Board) -> int:
        info = self.engine.analyse(board, chess.engine.Limit(time=self.seconds))
        score = info["score"].relative.score(mate_score=100000)
        return (score >= WON) - (score <= -WON)

    def moves(self, board: chess.Board) -> list[tuple[chess.Move, int, int]]:
        infos = self.engine.analyse(board, chess.engine.Limit(time=self.seconds), multipv=board.legal_moves.count())
        scores = [(i["pv"][0], i["score"].relative.score(mate_score=100000)) for i in infos]
        return [(move, (s >= WON) - (s <= -WON), 0) for move, s in scores]


def difficulty(judge, board: chess.Board, goal: str, own_moves: int) -> float:
    """Plays on for both sides and adds up how few good moves the player has each time."""
    board = board.copy()
    wanted = 0 if goal == "draw" else 1
    total = 0.0
    for _ in range(own_moves):
        if board.is_game_over():
            break
        moves = judge.moves(board)
        good = [m for m in moves if m[1] >= wanted]
        if not good:
            return -1  # not a sound exercise
        if len(moves) >= 3:
            total += {1: 1.0, 2: 0.5, 3: 0.25}.get(len(good), 0)
        board.push(good[0][0])
        if board.is_game_over():
            break
        board.push(judge.moves(board)[0][0])
    return total


def place(rng: random.Random, turn: bool, pieces: list[tuple[str, list[int]]]) -> chess.Board | None:
    board = chess.Board(None)
    board.turn = turn
    for symbol, squares in pieces:
        square = rng.choice(squares)
        if board.piece_at(square):
            return None
        board.set_piece_at(square, chess.Piece.from_symbol(symbol))
    if not board.is_valid() or board.is_check() or board.legal_moves.count() < 3:
        return None
    return board


def area(files, ranks) -> list[int]:
    """Ranks as written on the board, from 1."""
    return [chess.square(f, r - 1) for f in files for r in ranks]


ALL = list(chess.SQUARES)
PAWN = area(range(8), range(2, 8))


# --- Mates: from near to far


def mates(rng, pieces: str, count: int, farthest: int) -> list[tuple]:
    by_distance: dict[int, list[chess.Board]] = {}
    for _ in range(80_000):
        board = place(rng, True, [(p, ALL) for p in pieces + "k"])
        if board is None or Tables().outcome(board) != 1:
            continue
        by_distance.setdefault((TABLES.probe_dtz(board) + 1) // 2, []).append(board)
    found = []
    for i in range(count):
        target = round(2 + (farthest - 2) * i / (count - 1))
        near = min(by_distance, key=lambda d: (abs(d - target), d))
        boards = by_distance[near]
        inside = [b for b in boards if not rim(b.king(chess.BLACK))]
        choice = rng.choice(inside or boards)
        boards.remove(choice)
        if not boards:
            del by_distance[near]
        found.append((near, near, "mate", choice))
    return found


# --- Everything else: random positions of a kind, spread over the difficulties found


def spread(entries: list[tuple], count: int) -> list[tuple]:
    entries = sorted(entries, key=lambda e: e[0])
    if len(entries) <= count:
        return entries
    return [entries[round(i * (len(entries) - 1) / (count - 1))] for i in range(count)]


def quiet(board: chess.Board, move: chess.Move) -> bool:
    return not board.is_capture(move) and not move.promotion


def from_tables(rng, goal: str, count: int, make, most_good: int = 1) -> list[tuple]:
    judge, entries, seen = Tables(), [], set()
    for _ in range(60_000):
        board = make(rng)
        if board is None or board.epd() in seen or judge.outcome(board) != (goal == "win"):
            continue
        seen.add(board.epd())
        good = [m for m in judge.moves(board) if m[1] >= (goal == "win")]
        if len(good) > most_good or not quiet(board, good[0][0]):
            continue
        entries.append((difficulty(judge, board, goal, 8), 0, goal, board))
        if len(entries) >= 150:
            break
    return spread(entries, count)


def from_stockfish(rng, goal: str, count: int, make, most_good: int, tries: int = 240) -> list[tuple]:
    boards, seen = [], set()
    while len(boards) < tries:
        board = make(rng)
        if board is not None and board.epd() not in seen:
            seen.add(board.epd())
            boards.append(board)

    def look(part: list[chess.Board]) -> list[tuple]:
        judge, sure, entries = Stockfish(0.25), Stockfish(3), []
        for board in part:
            wanted = goal == "win"
            if judge.outcome(board) != wanted:
                continue
            good = [m for m in judge.moves(board) if m[1] >= wanted]
            if not 1 <= len(good) <= most_good or not quiet(board, good[0][0]):
                continue
            hard = difficulty(judge, board, goal, 5)
            if hard >= 0 and sure.outcome(board) == wanted:
                entries.append((hard, 0, goal, board))
        judge.engine.quit()
        sure.engine.quit()
        return entries

    with ThreadPoolExecutor(12) as pool:
        found = [e for part in pool.map(look, [boards[i::12] for i in range(12)]) for e in part]
    return spread(found, count)


def distance(a: int, b: int) -> int:
    return chess.square_distance(a, b)


def pawn_race(rng, turn):
    board = place(rng, turn, [("P", PAWN), ("K", ALL), ("k", ALL)])
    if board and distance(board.king(True), board.pieces(chess.PAWN, True).pop()) >= 4:
        return board


def two_races(rng):
    board = place(rng, True, [("P", area(range(8), range(4, 7))), ("p", area(range(8), range(3, 6))), ("K", ALL), ("k", ALL)])
    if board is None:
        return None
    black = board.pieces(chess.PAWN, False).pop()
    files = abs(chess.square_file(board.king(True)) - chess.square_file(black))
    return board if max(files, chess.square_rank(board.king(True))) > chess.square_rank(black) + 1 else None


def king_and_pawn(rng, turn):
    return place(rng, turn, [("P", area(range(1, 7), range(2, 6))), ("K", ALL), ("k", ALL)])


def locked_pawns(rng):
    file, rank = rng.randrange(8), rng.randrange(3, 6)
    return place(rng, True, [("P", area([file], [rank])), ("p", area([file], [rank + 1])), ("K", ALL), ("k", ALL)])


def queen_against_pawn(rng, turn):
    return place(rng, turn, [("Q", ALL), ("p", area(range(8), [2])), ("K", ALL), ("k", area(range(8), [1, 2, 3]))])


def rook_against_pawn(rng, turn):
    return place(rng, turn, [("R", ALL), ("p", area(range(8), [3, 4, 5])), ("K", ALL), ("k", area(range(8), range(2, 7)))])


def bishop_and_edge_pawn(rng, turn, wrong: bool):
    file = rng.choice([A, H])
    board = place(rng, turn, [("P", area([file], range(3, 7))), ("B", ALL), ("K", ALL), ("k", ALL)])
    if board is None:
        return None
    corner = chess.BB_SQUARES[chess.square(file, 7)] & chess.BB_LIGHT_SQUARES
    bishop = chess.BB_SQUARES[board.pieces(chess.BISHOP, True).pop()] & chess.BB_LIGHT_SQUARES
    return board if (bool(corner) != bool(bishop)) == wrong else None


def minor_against_rook(rng, piece):
    board = place(rng, False, [("R", ALL), (piece, ALL), ("K", ALL), ("k", ALL)])
    return board if board and distance(board.king(True), board.king(False)) <= 3 else None


def queen_against_rook(rng, count: int) -> list[tuple]:
    by_distance: dict[int, list[chess.Board]] = {}
    for _ in range(60_000):
        board = place(rng, True, [("Q", ALL), ("r", ALL), ("K", ALL), ("k", ALL)])
        if board is None or Tables().outcome(board) != 1:
            continue
        by_distance.setdefault((TABLES.probe_dtz(board) + 1) // 2, []).append(board)
    targets = [round(3 + 22 * i / (count - 1)) for i in range(count)]
    return [(t, 0, "win", rng.choice(by_distance[t])) for t in targets if t in by_distance]


def outside_pawn(rng):
    files = rng.sample([F, G, H], 2)
    others = rng.sample([F, G, H], rng.choice([2, 3]))  # with 3, White has no extra pawn
    return place(rng, True, [
        ("P", area([A, B], [3, 4, 5])), *[("P", area([f], [2, 3])) for f in files], *[("p", area([f], [6, 7])) for f in others],
        ("K", area(range(2, 6), [3, 4])), ("k", area(range(2, 6), [5, 6, 7])),
    ])


def breakthrough(rng):
    first = rng.randrange(6)
    return place(rng, True, [
        *[("P", area([first + i], [4, 5])) for i in range(3)], *[("p", area([first + i], [7, 7, 6])) for i in range(3)],
        ("K", area(range(8), [1, 2])), ("k", area(range(8), range(4, 9))),
    ])


def rook_and_pawn(rng, turn, files, ranks, near: int, defender: int):
    board = place(rng, turn, [("P", area(files, ranks)), ("R", ALL), ("r", ALL), ("K", ALL), ("k", ALL)])
    if board is None:
        return None
    pawn = board.pieces(chess.PAWN, True).pop()
    front = chess.square(chess.square_file(pawn), 7)
    if distance(board.king(True), pawn) > near or distance(board.king(False), front) > defender:
        return None
    return board


def pawn_with_rook_in_front(rng):
    file = rng.choice([A, H])
    other = [E, F, G, H] if file == A else [A, B, C, D]
    return place(rng, False, [
        ("P", area([file], [5, 6])), ("R", area([file], [7, 8])), ("r", area(range(8), range(3, 7))),
        ("K", area(range(8), range(2, 6))), ("k", area(other, [6, 7])),
    ])


def opposite_bishops(rng):
    first = rng.randrange(7)
    second = first + rng.choice([1, 1, 2, 3])
    if second > 7:
        return None
    board = place(rng, False, [
        ("P", area([first], [4, 5, 6])), ("P", area([second], [4, 5, 6])), ("B", ALL), ("b", ALL),
        ("K", area(range(8), range(3, 7))), ("k", area(range(8), range(5, 9))),
    ])
    if board is None:
        return None
    white, black = (bool(int(board.pieces(chess.BISHOP, c)) & chess.BB_LIGHT_SQUARES) for c in (True, False))
    return board if white != black else None


def lesson_series(rng) -> dict:
    return {
        "Two rooks": lambda: mates(rng, "KRR", 6, 7),
        "Queen": lambda: mates(rng, "KQ", 8, 10),
        "Rook": lambda: mates(rng, "KR", 10, 16),
        "Two bishops": lambda: mates(rng, "KBB", 10, 18),
        "Bishop and knight": lambda: mates(rng, "KBN", 14, 32),
        "The square of the pawn": lambda: from_tables(rng, "draw", 5, lambda r: pawn_race(r, False))
        + from_tables(rng, "draw", 5, two_races),
        "Opposition and key squares": lambda: from_tables(rng, "win", 7, lambda r: king_and_pawn(r, True))
        + from_tables(rng, "draw", 5, lambda r: king_and_pawn(r, False)),
        "Waiting and losing a move": lambda: from_tables(rng, "win", 10, locked_pawns),
        "Outside passed pawn": lambda: from_stockfish(rng, "win", 9, outside_pawn, 6, tries=1200),
        "Breakthrough": lambda: from_stockfish(rng, "win", 8, breakthrough, 2),
        "Pawn one step from promotion": lambda: from_tables(rng, "win", 6, lambda r: queen_against_pawn(r, True), 4)
        + from_tables(rng, "draw", 4, lambda r: queen_against_pawn(r, False)),
        "Building a bridge": lambda: from_stockfish(rng, "win", 4, lambda r: rook_and_pawn(r, True, range(1, 7), [7], 1, 3), 8)
        + from_stockfish(rng, "win", 6, lambda r: rook_and_pawn(r, True, range(1, 7), [5, 6], 2, 3), 5),
        "Third-row defence": lambda: from_stockfish(rng, "draw", 9, lambda r: rook_and_pawn(r, False, range(1, 7), [4, 5, 6], 2, 2), 4),
        "Rook's pawn: defence from the side": lambda: from_stockfish(rng, "draw", 8, pawn_with_rook_in_front, 4),
        "Rook against pawn": lambda: from_tables(rng, "win", 6, lambda r: rook_against_pawn(r, True))
        + from_tables(rng, "draw", 5, lambda r: rook_against_pawn(r, False)),
        "Wrong bishop": lambda: from_tables(rng, "draw", 6, lambda r: bishop_and_edge_pawn(r, False, True))
        + from_tables(rng, "win", 5, lambda r: bishop_and_edge_pawn(r, True, True)),
        "Bishops of opposite colours": lambda: from_stockfish(rng, "draw", 8, opposite_bishops, 3),
        "Queen against rook": lambda: queen_against_rook(rng, 9),
        "Rook against bishop": lambda: from_tables(rng, "draw", 9, lambda r: minor_against_rook(r, "b")),
        "Rook against knight": lambda: from_tables(rng, "draw", 9, lambda r: minor_against_rook(r, "n")),
    }


def written() -> dict[str, list[tuple[str, chess.Board]]]:
    """The exercises in endgames.txt."""
    lessons: dict = {}
    for row in (ASSETS / "endgames.txt").read_text(encoding="utf-8").splitlines():
        word, _, rest = row.partition(" ")
        if word == "##":
            lessons[title := rest] = []
        elif word in ("mate", "win", "draw"):
            lessons[title].append((word, rest.split(" ", 1)[0], chess.Board(rest.split(" ", 1)[1] + " - - 0 1")))
    return lessons


def rate(goal: str, side: str, board: chess.Board) -> tuple:
    """Difficulty of an exercise from endgames.txt, measured like the others."""
    small = len(board.piece_map()) <= 4
    if goal == "mate":
        moves = (abs(TABLES.probe_dtz(board)) + 1) // 2
        return moves, moves
    if small and "q" in board.board_fen().lower() and "r" in board.board_fen().lower():
        return (abs(TABLES.probe_dtz(board)) + 1) // 2, 0
    judge = Tables() if small else Stockfish(0.25)
    if board.turn != (side == "white"):  # the opponent begins
        board = board.copy()
        board.push(judge.moves(board)[0][0])
    hard = difficulty(judge, board, goal, 8 if small else 5)
    if not small:
        judge.engine.quit()
    return hard, 0


def series(title: str) -> list[tuple]:
    """(difficulty, moves to mate, goal, side, position), from easy to hard."""
    rng = random.Random(title)
    entries = [(*rate(goal, side, board), goal, side, board) for goal, side, board in written()[title]]
    for hard, mate, goal, board in lesson_series(rng)[title]():
        if goal != "mate" and rng.random() < 0.5:
            board = board.mirror()  # colours the other way round
        entries.append((hard, mate, goal, "white" if board.turn else "black", board))
    unique = {e[4].epd(): e for e in reversed(entries)}
    entries = sorted(unique.values(), key=lambda e: e[0])
    print(f"{title}: {len(entries)}, difficulty {' '.join(f'{e[0]:g}' for e in entries)}", flush=True)
    return entries


def rows(title: str, entries: list[tuple]) -> str:
    text = f"## {title}\n"
    for i, (_, mate, goal, side, board) in enumerate(entries):
        text += f"{i * 3 // len(entries)} {mate} {goal} {side} {board.board_fen()} {'w' if board.turn else 'b'}\n"
    return text


def main() -> None:
    titles = list(written())
    file = ASSETS / "exercises.txt"
    if len(sys.argv) > 2:
        title = sys.argv[2]
        before, _, after = file.read_text(encoding="utf-8").partition(f"## {title}\n")
        rest = after[after.find("## "):] if "## " in after else ""
        file.write_text(before + rows(title, series(title)) + rest, encoding="utf-8", newline="\n")
        return
    if set(titles) != set(lesson_series(random.Random())):
        raise ValueError("lessons and series don't match")
    with_engine = [t for t in titles if any(len(b.piece_map()) > 4 for _, _, b in written()[t])]
    with ProcessPoolExecutor() as pool:
        rest = [t for t in titles if t not in with_engine]
        found = dict(zip(rest, pool.map(series, rest)))
    for title in with_engine:  # one at a time, as each uses all processors
        found[title] = series(title)
    texts = [rows(title, found[title]) for title in titles]
    file.write_text("# Made by tools/build_exercises.py\n" + "".join(texts), encoding="utf-8", newline="\n")
    print(f"{sum(map(len, found.values()))} exercises")


if __name__ == "__main__":
    main()
