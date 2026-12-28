"""Check every claim in src/main/assets/endgames.txt with Stockfish and the endgame tablebases.

    uv run --no-project --with chess python android-app/ps-chess/tools/check_endgames.py <Stockfish for this computer>

A page's result must be right, its moves legal, and no move may change the result. Each exercise must be winnable,
or a draw. Also lists how many moves keep the result, which shows how hard an exercise is.
"""

import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import chess
import chess.engine

ASSETS = Path(__file__).resolve().parents[1] / "src/main/assets"
WON = 250  # hundredths of a pawn; the same limit as in Practice.kt
RESULTS = {"White wins": 1, "Draw": 0, "Black wins": -1}
errors = []


def result(program: str, board: chess.Board, seconds: float = 2.0) -> tuple[int, str]:
    if board.is_checkmate():
        return (-1 if board.turn else 1), "mate"
    if board.is_stalemate() or board.is_insufficient_material():
        return 0, "draw"
    with chess.engine.SimpleEngine.popen_uci(program) as engine:
        engine.configure({"SyzygyPath": str(ASSETS / "syzygy"), "Hash": 128})
        info = engine.analyse(board, chess.engine.Limit(time=seconds))
    score = info["score"].white().score(mate_score=100000)
    return (score >= WON) - (score <= -WON), f"{score} depth {info['depth']} {board.variation_san(info['pv'][:8])}"


def parse(fen: str) -> chess.Board:
    board = chess.Board(fen.strip() + " - - 0 1")
    if not board.is_valid():
        raise ValueError(f"impossible position {fen}: {board.status()!r}")
    return board


def check_page(program: str, lesson: str, fen: str, claim: str, moves: list[str]) -> None:
    board = parse(fen)
    for i, san in enumerate([None, *moves]):
        if san:
            try:
                board.push_san(san)
            except ValueError as error:
                errors.append(f"{lesson}: {fen}: {error}")
                return
        found, why = result(program, board)
        if found != RESULTS[claim]:
            errors.append(f"{lesson}: {fen}: not '{claim}' after {i} moves ({san}): {why}")
            return


def check_exercise(program: str, lesson: str, goal: str, side: str, fen: str) -> str:
    board = parse(fen)
    wanted = 0 if goal == "draw" else 1 if side == "white" else -1
    found, why = result(program, board)
    if found != wanted:
        errors.append(f"{lesson}: exercise {fen}: {found}, wanted {wanted}: {why}")
    keep = []
    for move in list(board.legal_moves):
        san = board.san(move)
        board.push(move)
        if result(program, board, 0.5)[0] == wanted:
            keep.append(san)
        board.pop()
    return f"{lesson}: {goal} {side} {fen}: {len(keep)} of {board.legal_moves.count()} moves: {' '.join(keep[:6])}"


def main(program: str) -> None:
    jobs, lesson, page = [], "", None
    for row in (ASSETS / "endgames.txt").read_text(encoding="utf-8").splitlines() + ["## end"]:
        word, _, rest = row.partition(" ")
        if page and word in ("##", "#", "page", "mate", "win", "draw"):
            jobs.append((check_page, (program, lesson, *page)))
            page = None
        if word == "##":
            lesson = rest
        elif word == "page":
            fen, claim = rest.split(" | ")
            page = (fen, claim, [])
        elif word == "moves":
            page = (*page[:2], rest.split())
        elif word in ("mate", "win", "draw"):
            side, fen = rest.split(" ", 1)
            jobs.append((check_exercise, (program, lesson, word, side, fen)))
    with ThreadPoolExecutor(8) as pool:
        for lesson, future in [(arguments[1], pool.submit(check, *arguments)) for check, arguments in jobs]:
            try:
                if text := future.result():
                    print(text)
            except ValueError as error:
                errors.append(f"{lesson}: {error}")
    print(f"{len(jobs)} pages and exercises checked, {len(errors)} errors")
    print("\n".join(errors))
    sys.exit(bool(errors))


if __name__ == "__main__":
    main(sys.argv[1])
