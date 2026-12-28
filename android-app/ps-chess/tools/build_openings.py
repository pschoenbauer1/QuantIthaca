"""Rebuild src/main/assets/openings.tsv from Lichess' opening list (CC0, public domain).

    git clone --depth 1 https://github.com/lichess-org/chess-openings.git <folder>
    uv run --no-project --with chess python android-app/ps-chess/tools/build_openings.py <folder>

Each output row: ECO code, name, moves from the start in UCI notation.
"""

import csv
import io
import sys
from pathlib import Path

import chess.pgn

OUT = Path(__file__).resolve().parents[1] / "src/main/assets/openings.tsv"


def main(folder: Path) -> None:
    rows = []
    for volume in "abcde":
        with open(folder / f"{volume}.tsv", encoding="utf-8", newline="") as file:
            for row in csv.DictReader(file, delimiter="\t"):
                game = chess.pgn.read_game(io.StringIO(row["pgn"]))
                if game is None or game.errors:
                    raise ValueError(f"cannot read {row}")
                moves = " ".join(move.uci() for move in game.mainline_moves())
                rows.append(f"{row['eco']}\t{row['name']}\t{moves}\n")
    OUT.write_text("".join(rows), encoding="utf-8", newline="\n")
    print(f"{len(rows)} openings written to {OUT}")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
