"""SQLite-backed storage for the Universe > Set > Element personal organizer."""

from __future__ import annotations

import shutil
import sqlite3
import uuid
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator

from PIL import Image, ImageOps

REPO_ROOT = Path(__file__).resolve().parents[1]
DB_PATH = REPO_ROOT / "universe" / "universe.db"
PHOTOS_DIR = REPO_ROOT / "universe" / "photos"
THUMB_SIZE = 320

SCHEMA = """
CREATE TABLE IF NOT EXISTS universes (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT NOT NULL,
    created_at  TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS sets (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    universe_id INTEGER NOT NULL REFERENCES universes(id) ON DELETE CASCADE,
    name        TEXT NOT NULL,
    created_at  TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS elements (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    set_id      INTEGER NOT NULL REFERENCES sets(id) ON DELETE CASCADE,
    name        TEXT NOT NULL,
    created_at  TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS notes (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    element_id  INTEGER NOT NULL REFERENCES elements(id) ON DELETE CASCADE,
    body        TEXT NOT NULL,
    created_at  TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS photos (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    element_id   INTEGER NOT NULL REFERENCES elements(id) ON DELETE CASCADE,
    file_path    TEXT NOT NULL,
    thumb_path   TEXT,
    caption      TEXT,
    created_at   TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS links (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    element_id   INTEGER NOT NULL REFERENCES elements(id) ON DELETE CASCADE,
    link_type    TEXT NOT NULL CHECK (link_type IN ('calendar', 'email', 'file')),
    title        TEXT NOT NULL,
    url          TEXT NOT NULL,
    external_id  TEXT,
    created_at   TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE INDEX IF NOT EXISTS idx_sets_universe_id ON sets(universe_id);
CREATE INDEX IF NOT EXISTS idx_elements_set_id ON elements(set_id);
CREATE INDEX IF NOT EXISTS idx_notes_element_id ON notes(element_id);
CREATE INDEX IF NOT EXISTS idx_photos_element_id ON photos(element_id);
CREATE INDEX IF NOT EXISTS idx_links_element_id ON links(element_id);
"""


@contextmanager
def db_session() -> Iterator[sqlite3.Connection]:
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


def init_db() -> None:
    with db_session() as conn:
        conn.executescript(SCHEMA)
        columns = {row["name"] for row in conn.execute("PRAGMA table_info(photos)").fetchall()}
        if "thumb_path" not in columns:
            conn.execute("ALTER TABLE photos ADD COLUMN thumb_path TEXT")


def _make_thumbnail(source_path: Path, dest_path: Path) -> None:
    with Image.open(source_path) as img:
        img = ImageOps.exif_transpose(img)
        thumb = ImageOps.fit(img.convert("RGB"), (THUMB_SIZE, THUMB_SIZE), Image.LANCZOS)
        thumb.save(dest_path, format="JPEG", quality=80)


def _rmtree_element_photos(element_id: int) -> None:
    shutil.rmtree(PHOTOS_DIR / str(element_id), ignore_errors=True)


# --- Universes ---


def create_universe(name: str) -> int:
    with db_session() as conn:
        return conn.execute("INSERT INTO universes (name) VALUES (?)", (name,)).lastrowid


def list_universes() -> list[sqlite3.Row]:
    with db_session() as conn:
        return conn.execute("SELECT * FROM universes ORDER BY name").fetchall()


def get_universe(universe_id: int) -> sqlite3.Row | None:
    with db_session() as conn:
        return conn.execute("SELECT * FROM universes WHERE id = ?", (universe_id,)).fetchone()


def delete_universe(universe_id: int) -> None:
    with db_session() as conn:
        element_ids = [
            row["id"]
            for row in conn.execute(
                """
                SELECT elements.id FROM elements
                JOIN sets ON sets.id = elements.set_id
                WHERE sets.universe_id = ?
                """,
                (universe_id,),
            ).fetchall()
        ]
        conn.execute("DELETE FROM universes WHERE id = ?", (universe_id,))
    for element_id in element_ids:
        _rmtree_element_photos(element_id)


# --- Sets ---


def create_set(universe_id: int, name: str) -> int:
    with db_session() as conn:
        return conn.execute(
            "INSERT INTO sets (universe_id, name) VALUES (?, ?)", (universe_id, name)
        ).lastrowid


def list_sets(universe_id: int) -> list[sqlite3.Row]:
    with db_session() as conn:
        return conn.execute(
            "SELECT * FROM sets WHERE universe_id = ? ORDER BY name", (universe_id,)
        ).fetchall()


def get_set(set_id: int) -> sqlite3.Row | None:
    with db_session() as conn:
        return conn.execute("SELECT * FROM sets WHERE id = ?", (set_id,)).fetchone()


def delete_set(set_id: int) -> None:
    with db_session() as conn:
        element_ids = [
            row["id"] for row in conn.execute("SELECT id FROM elements WHERE set_id = ?", (set_id,)).fetchall()
        ]
        conn.execute("DELETE FROM sets WHERE id = ?", (set_id,))
    for element_id in element_ids:
        _rmtree_element_photos(element_id)


# --- Elements ---


def create_element(set_id: int, name: str) -> int:
    with db_session() as conn:
        return conn.execute(
            "INSERT INTO elements (set_id, name) VALUES (?, ?)", (set_id, name)
        ).lastrowid


def list_elements(set_id: int) -> list[sqlite3.Row]:
    with db_session() as conn:
        return conn.execute(
            "SELECT * FROM elements WHERE set_id = ? ORDER BY name", (set_id,)
        ).fetchall()


def get_element(element_id: int) -> sqlite3.Row | None:
    with db_session() as conn:
        return conn.execute("SELECT * FROM elements WHERE id = ?", (element_id,)).fetchone()


def delete_element(element_id: int) -> None:
    with db_session() as conn:
        conn.execute("DELETE FROM elements WHERE id = ?", (element_id,))
    _rmtree_element_photos(element_id)


# --- Notes ---


def add_note(element_id: int, body: str) -> int:
    with db_session() as conn:
        return conn.execute(
            "INSERT INTO notes (element_id, body) VALUES (?, ?)", (element_id, body)
        ).lastrowid


def list_notes(element_id: int) -> list[sqlite3.Row]:
    with db_session() as conn:
        return conn.execute(
            "SELECT * FROM notes WHERE element_id = ? ORDER BY created_at DESC", (element_id,)
        ).fetchall()


def update_note(note_id: int, body: str) -> None:
    with db_session() as conn:
        conn.execute("UPDATE notes SET body = ? WHERE id = ?", (body, note_id))


def delete_note(note_id: int) -> None:
    with db_session() as conn:
        conn.execute("DELETE FROM notes WHERE id = ?", (note_id,))


# --- Photos ---


def add_photo(element_id: int, uploaded_file, caption: str | None) -> int:
    element_dir = PHOTOS_DIR / str(element_id)
    element_dir.mkdir(parents=True, exist_ok=True)
    safe_name = Path(uploaded_file.name).name
    unique = uuid.uuid4().hex
    dest_path = element_dir / f"{unique}_{safe_name}"
    dest_path.write_bytes(uploaded_file.getvalue())

    thumb_path = element_dir / f"{unique}_thumb.jpg"
    _make_thumbnail(dest_path, thumb_path)

    rel_path = str(dest_path.relative_to(REPO_ROOT))
    rel_thumb_path = str(thumb_path.relative_to(REPO_ROOT))
    with db_session() as conn:
        return conn.execute(
            "INSERT INTO photos (element_id, file_path, thumb_path, caption) VALUES (?, ?, ?, ?)",
            (element_id, rel_path, rel_thumb_path, caption),
        ).lastrowid


def list_photos(element_id: int) -> list[sqlite3.Row]:
    with db_session() as conn:
        return conn.execute(
            "SELECT * FROM photos WHERE element_id = ? ORDER BY created_at DESC", (element_id,)
        ).fetchall()


def get_or_create_thumbnail(photo_row: sqlite3.Row) -> str:
    """Return the relative thumb path for a photo row, generating and persisting
    it if missing (legacy rows added before thumbnails existed)."""
    if photo_row["thumb_path"]:
        return photo_row["thumb_path"]
    source = REPO_ROOT / photo_row["file_path"]
    thumb_path = source.parent / f"{source.stem}_thumb.jpg"
    _make_thumbnail(source, thumb_path)
    rel_thumb = str(thumb_path.relative_to(REPO_ROOT))
    with db_session() as conn:
        conn.execute("UPDATE photos SET thumb_path = ? WHERE id = ?", (rel_thumb, photo_row["id"]))
    return rel_thumb


def delete_photo(photo_id: int) -> None:
    with db_session() as conn:
        row = conn.execute("SELECT file_path, thumb_path FROM photos WHERE id = ?", (photo_id,)).fetchone()
        conn.execute("DELETE FROM photos WHERE id = ?", (photo_id,))
    if row:
        (REPO_ROOT / row["file_path"]).unlink(missing_ok=True)
        if row["thumb_path"]:
            (REPO_ROOT / row["thumb_path"]).unlink(missing_ok=True)


# --- Links (calendar / email / file) ---


def add_link(element_id: int, link_type: str, title: str, url: str, external_id: str | None = None) -> int:
    with db_session() as conn:
        return conn.execute(
            "INSERT INTO links (element_id, link_type, title, url, external_id) VALUES (?, ?, ?, ?, ?)",
            (element_id, link_type, title, url, external_id),
        ).lastrowid


def list_links(element_id: int, link_type: str | None = None) -> list[sqlite3.Row]:
    with db_session() as conn:
        if link_type is None:
            return conn.execute(
                "SELECT * FROM links WHERE element_id = ? ORDER BY created_at DESC", (element_id,)
            ).fetchall()
        return conn.execute(
            "SELECT * FROM links WHERE element_id = ? AND link_type = ? ORDER BY created_at DESC",
            (element_id, link_type),
        ).fetchall()


def delete_link(link_id: int) -> None:
    with db_session() as conn:
        conn.execute("DELETE FROM links WHERE id = ?", (link_id,))
