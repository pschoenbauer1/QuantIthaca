"""Rebuild src/main/assets/games.txt: which moves strong players choose, and how they score.

Games come from the Lichess Elite Database (https://database.nikonoel.fr), a selection of Lichess'
public-domain games: players rated 2500+ against 2300+, without bullet. Download the monthly zip files, then:

    uv run --no-project --with chess python android-app/ps-chess/tools/build_games.py <folder with zips>

Run build_openings.py first: every named opening is included, also those nobody plays.

Output: one row per position; the first is the start and row numbers, from 0, are the ids.
    <games> [<move> <id of the next position> <games> <White wins> <draws>]...
A position's games include those that went on with a move too rare to list.
"""

import re
import sys
import zipfile
from collections import defaultdict
from pathlib import Path

import chess

ASSETS = Path(__file__).resolve().parents[1] / "src/main/assets"
PLIES = 30  # 15 moves by each side
MIN_GAMES = 100  # rarer moves are left out

RESULTS = {"1-0": (1, 0), "1/2-1/2": (0, 1), "0-1": (0, 0)}
NOT_MOVES = re.compile(r"\{[^}]*\}|\d+\.+|[?!]+")


def read_games(folder: Path):
    """Yields (first moves, result) for every finished game from the normal starting position."""
    for path in sorted(folder.glob("*.zip")):
        count = 0
        with zipfile.ZipFile(path) as archive:
            for name in archive.namelist():
                with archive.open(name) as file:
                    result, usable, text = None, True, []
                    for raw in file:
                        line = raw.decode("utf-8", "replace").strip()
                        if line.startswith("["):
                            if text:
                                if result and usable:
                                    count += 1
                                    yield first_moves(text), result
                                result, usable, text = None, True, []
                            if line.startswith("[Result "):
                                result = RESULTS.get(line.split('"')[1])
                            elif line.startswith("[FEN "):
                                usable = False
                        elif line:
                            text.append(line)
                    if text and result and usable:
                        count += 1
                        yield first_moves(text), result
        print(f"{path.name}: {count} games", flush=True)


def first_moves(text: list[str]) -> tuple[str, ...]:
    # A row holds about 7 moves by each side; 8 rows are plenty for PLIES
    moves = NOT_MOVES.sub(" ", " ".join(text[:8])).split()
    return tuple(sys.intern(m) for m in moves[:PLIES] if m not in RESULTS and m != "*")


class Graph:
    def __init__(self) -> None:
        self.ids: dict[str, int] = {}
        self.boards: list[chess.Board] = []
        self.edges: list[dict[str, list[int]]] = []  # move -> [next id, games, White wins, draws]
        self.totals: list[int] = []
        self.add(chess.Board())

    def add(self, board: chess.Board) -> int:
        key = board.epd()
        if key not in self.ids:
            self.ids[key] = len(self.boards)
            self.boards.append(board)
            self.edges.append({})
            self.totals.append(0)
        return self.ids[key]

    def follow(self, position: int, move: chess.Move) -> list[int]:
        uci = move.uci()
        if uci not in self.edges[position]:
            board = self.boards[position].copy(stack=False)
            board.push(move)
            self.edges[position][uci] = [self.add(board), 0, 0, 0]
        return self.edges[position][uci]


def count_games(graph: Graph, games: list) -> None:
    """All games together, one move at a time, so that only moves that are common enough are followed."""
    at = [(0, moves, result) for moves, result in games]
    for ply in range(PLIES):
        counts: dict[tuple[int, str], list[int]] = defaultdict(lambda: [0, 0, 0])
        for position, moves, (white, draw) in at:
            if ply < len(moves):
                count = counts[position, moves[ply]]
                count[0] += 1
                count[1] += white
                count[2] += draw
        # A tenth of the limit here, as other move orders may add to the same position later on
        after = {}
        for (position, san), (n, white, draws) in counts.items():
            graph.totals[position] += n
            if n >= MIN_GAMES / 10:
                edge = graph.follow(position, graph.boards[position].parse_san(san))
                edge[1] += n
                edge[2] += white
                edge[3] += draws
                after[position, san] = edge[0]
        at = [
            (after[position, moves[ply]], moves, result)
            for position, moves, result in at
            if ply < len(moves) and (position, moves[ply]) in after
        ]
        print(f"half-move {ply + 1}: {len(at)} games, {len(graph.boards)} positions", flush=True)


def main(folder: Path) -> None:
    graph = Graph()
    named = set()  # (position, move) to keep whatever the numbers
    for row in (ASSETS / "openings.tsv").read_text(encoding="utf-8").splitlines():
        position = 0
        for uci in row.split("\t")[2].split():
            named.add((position, uci))
            position = graph.follow(position, chess.Move.from_uci(uci))[0]
    count_games(graph, list(read_games(folder)))

    # Number what remains, starting from the beginning
    kept = [0]
    ids = {0: 0}
    rows = []
    for position in kept:  # grows while we go through it
        row = [str(graph.totals[position])]
        for uci, (to, n, white, draws) in sorted(graph.edges[position].items(), key=lambda e: -e[1][1]):
            if n < MIN_GAMES and (position, uci) not in named:
                continue
            if to not in ids:
                ids[to] = len(kept)
                kept.append(to)
            row.append(f"{uci} {ids[to]} {n} {white} {draws}")
        rows.append(" ".join(row))
    (ASSETS / "games.txt").write_text("\n".join(rows) + "\n", encoding="utf-8", newline="\n")
    print(f"{graph.totals[0]} games, {len(rows)} positions")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
