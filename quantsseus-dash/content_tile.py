"""A content tile with tap-to-open/navigate and long-press-to-reveal-delete-menu
gestures. Used for Notes, Photos, and Calendar/Email/File links on the Universe
page. declare_component must live in a real importable module, not a
pages/*.py script (see svg_button.py for the same lesson)."""

from pathlib import Path

import streamlit as st
import streamlit.components.v1 as components

_content_tile_component = components.declare_component(
    "content_tile",
    path=str(Path(__file__).resolve().parent / "content_tile_component"),
)


def content_tile(html: str, key: str, url: str | None = None, size: int = 100, square: bool = True) -> str | None:
    """Render a tile. If `url` is given, a short tap navigates there directly
    (client-side, same tab) instead of round-tripping through Python. Returns
    'open' on a short tap when no `url` is given, 'delete' when Delete is
    chosen from the long-press menu, or None on runs with no new action.
    If `square` is False, the tile is a fixed-height row (`size` px tall)
    instead of a tile sized to match its column width."""
    result = _content_tile_component(html=html, url=url, size=size, square=square, key=key, default=None)
    last_key = f"_{key}_last_seq"
    last = st.session_state.get(last_key, 0)
    if result and result.get("seq") != last:
        st.session_state[last_key] = result["seq"]
        return result["action"]
    return None
