import random
from collections import Counter

from init import init

init()

import streamlit as st

from svg_button import svg_button

st.set_page_config(page_title="Mastermind", layout="wide")
st.markdown(
    """
    <style>
    [data-testid="stHeader"] { display: none; }
    [data-testid="stSidebar"] { display: none; }
    .block-container, .stMainBlockContainer { padding-top: 0.5rem; max-width: 100%; }
    .stApp { background-color: #000000; color: #FFFFFF; }
    div[data-testid="stButton"] button {
        background-color: #333333;
        color: #FFFFFF;
        border: 1px solid #666666;
    }
    div[data-testid="stHorizontalBlock"] {
        flex-wrap: nowrap !important;
    }
    div[data-testid="stHorizontalBlock"] > div {
        min-width: 0;
    }
    </style>
    <a href='/' target='_self' style='font-size: 0.9rem;'>&larr; Back</a>
    <div style='font-size: 1rem; font-weight: 600; margin: 0;'>Mastermind</div>
    """,
    unsafe_allow_html=True,
)

CODE_LENGTH = 4
MAX_GUESSES = 10
COLORS = {
    "Red": "#E53935",
    "Green": "#43A047",
    "Blue": "#1E88E5",
    "Yellow": "#FDD835",
    "Orange": "#FB8C00",
    "Purple": "#8E24AA",
}
COLOR_NAMES = list(COLORS.keys())


def new_game() -> None:
    if st.session_state.get("allow_duplicates", True):
        st.session_state["secret"] = random.choices(COLOR_NAMES, k=CODE_LENGTH)
    else:
        st.session_state["secret"] = random.sample(COLOR_NAMES, k=CODE_LENGTH)
    st.session_state["guesses"] = []
    st.session_state["won"] = False
    st.session_state["current_guess"] = [None] * CODE_LENGTH
    st.session_state["selected_color"] = None


def score_guess(secret: list[str], guess: list[str]) -> tuple[int, int]:
    black = sum(s == g for s, g in zip(secret, guess))
    total = sum((Counter(secret) & Counter(guess)).values())
    return black, total - black


def color_dot(hex_color: str, glow: bool = False) -> str:
    style = "filter: drop-shadow(0 0 5px #FFFFFF) drop-shadow(0 0 5px #FFFFFF);" if glow else ""
    return (
        f"<svg width='48' height='48' viewBox='0 0 48 48' style='{style}'>"
        f"<circle cx='24' cy='24' r='20' fill='{hex_color}'/></svg>"
    )


def empty_dot() -> str:
    return (
        "<svg width='48' height='48' viewBox='0 0 48 48'>"
        "<circle cx='24' cy='24' r='20' fill='#333333' stroke='#666666' stroke-width='2' stroke-dasharray='4,3'/>"
        "</svg>"
    )


def peg_row(colors: list[str]) -> str:
    dots = "".join(
        f"<span style='display:inline-block; width:24px; height:24px; border-radius:50%; "
        f"background:{COLORS[c]}; margin-right:6px; border:1px solid #444;'></span>"
        for c in colors
    )
    return f"<div>{dots}</div>"


st.checkbox("Allow duplicate colors", value=True, key="allow_duplicates")

if "secret" not in st.session_state:
    new_game()

if st.session_state.get("confirm_new_game"):
    st.warning("Start a new game? Current progress will be lost.")
    yes_col, no_col = st.columns(2)
    with yes_col:
        if st.button("Yes, start over", use_container_width=True):
            new_game()
            st.session_state["confirm_new_game"] = False
            st.rerun()
    with no_col:
        if st.button("Cancel", use_container_width=True):
            st.session_state["confirm_new_game"] = False
            st.rerun()
elif st.button("New Game", use_container_width=True):
    st.session_state["confirm_new_game"] = True
    st.rerun()

game_over = st.session_state["won"] or len(st.session_state["guesses"]) >= MAX_GUESSES

if not game_over:
    color_cols = st.columns(len(COLOR_NAMES))
    for col, name in zip(color_cols, COLOR_NAMES):
        with col:
            selected = st.session_state["selected_color"] == name
            if svg_button(color_dot(COLORS[name], glow=selected), key=f"color_{name}"):
                st.session_state["selected_color"] = name
                st.rerun()

    slot_cols = st.columns(CODE_LENGTH)
    for i, col in enumerate(slot_cols):
        with col:
            current = st.session_state["current_guess"][i]
            badge = color_dot(COLORS[current]) if current else empty_dot()
            if svg_button(badge, key=f"slot_{i}"):
                if st.session_state["selected_color"]:
                    st.session_state["current_guess"][i] = st.session_state["selected_color"]
                    st.rerun()

    filled = all(st.session_state["current_guess"])
    if st.button("Guess", disabled=not filled, use_container_width=True):
        guess = st.session_state["current_guess"]
        black, white = score_guess(st.session_state["secret"], guess)
        st.session_state["guesses"].append((guess, black, white))
        if black == CODE_LENGTH:
            st.session_state["won"] = True
        st.session_state["current_guess"] = [None] * CODE_LENGTH
        st.rerun()
else:
    if st.session_state["won"]:
        st.success(f"🎉 Cracked it in {len(st.session_state['guesses'])} guesses!")
    else:
        st.error("Out of guesses.")
        st.markdown(peg_row(st.session_state["secret"]), unsafe_allow_html=True)

st.markdown("---")
for i, (guess, black, white) in enumerate(reversed(st.session_state["guesses"]), start=1):
    left, right = st.columns([3, 1])
    with left:
        st.markdown(peg_row(guess), unsafe_allow_html=True)
    with right:
        st.markdown(f"⚫ {black}  ⚪ {white}")
