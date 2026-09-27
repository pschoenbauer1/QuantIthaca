"""A clickable-SVG Streamlit component (declare_component must live in a real
importable module, not a pages/*.py script — Streamlit can't resolve the
caller's module there and raises 'module is None')."""

from pathlib import Path

import streamlit as st
import streamlit.components.v1 as components

_svg_button_component = components.declare_component(
    "svg_button",
    path=str(Path(__file__).resolve().parent / "svg_button_component"),
)


def svg_button(svg: str, key: str, size: int = 76) -> bool:
    """Render a clickable SVG. Returns True on the run where it was just clicked."""
    count = _svg_button_component(svg=svg, size=size, key=key, default=0)
    last_key = f"_{key}_last_count"
    last = st.session_state.get(last_key, 0)
    if count and count != last:
        st.session_state[last_key] = count
        return True
    return False
