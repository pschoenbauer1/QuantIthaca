from init import init

init()

import base64
import importlib
import mimetypes

import streamlit as st

import universe.db as db
from content_tile import content_tile
from svg_button import svg_button

importlib.reload(db)

st.set_page_config(page_title="Universe", layout="wide")
st.markdown(
    """
    <style>
    [data-testid="stHeader"] { display: none; }
    [data-testid="stSidebar"] { display: none; }
    .block-container, .stMainBlockContainer { padding-top: 0.5rem; max-width: 100%; }
    .stApp { background-color: #000000; color: #FFFFFF; }
    div[data-testid="stButton"] button,
    div[data-testid="stFormSubmitButton"] button,
    div[data-testid="stFileUploader"] button {
        background-color: #333333;
        color: #FFFFFF;
        border: 1px solid #666666;
    }
    div[data-testid="stTextInput"] input,
    div[data-testid="stTextArea"] textarea {
        background-color: #333333;
        color: #FFFFFF;
        border: 1px solid #666666;
    }
    div[data-testid="stFileUploaderDropzone"] {
        background-color: #333333;
        border: 1px solid #666666;
    }
    div[data-testid="stFileUploaderDropzone"] small {
        color: #CCCCCC;
    }
    div[data-testid="stHorizontalBlock"] {
        flex-wrap: nowrap !important;
    }
    div[data-testid="stHorizontalBlock"] > div {
        min-width: 0;
    }
    </style>
    <a href='/' target='_self' style='font-size: 0.9rem;'>&larr; Back</a>
    <div style='font-size: 1rem; font-weight: 600; margin: 0;'>Universe</div>
    """,
    unsafe_allow_html=True,
)

db.init_db()

st.session_state.setdefault("uni_universe_id", None)
st.session_state.setdefault("uni_set_id", None)
st.session_state.setdefault("uni_element_id", None)
st.session_state.setdefault("uni_confirm_delete", None)
st.session_state.setdefault("uni_add_mode", None)
st.session_state.setdefault("uni_editing_note_id", None)
st.session_state.setdefault("uni_viewing_photo_id", None)


def go_to(universe_id=None, set_id=None, element_id=None) -> None:
    st.session_state["uni_universe_id"] = universe_id
    st.session_state["uni_set_id"] = set_id
    st.session_state["uni_element_id"] = element_id
    st.rerun()


def render_delete_confirm() -> bool:
    """If a delete is pending confirmation, render the Yes/Cancel gate and return True (caller should stop rendering the list)."""
    pending = st.session_state["uni_confirm_delete"]
    if not pending:
        return False
    kind, obj_id, label = pending
    st.warning(f"Delete '{label}'? This will also delete everything inside it.")
    yes_col, no_col = st.columns(2)
    with yes_col:
        if st.button("Yes, delete", use_container_width=True, key="uni_confirm_yes"):
            if kind == "universe":
                db.delete_universe(obj_id)
            elif kind == "set":
                db.delete_set(obj_id)
            elif kind == "element":
                db.delete_element(obj_id)
            elif kind == "note":
                db.delete_note(obj_id)
            elif kind == "photo":
                db.delete_photo(obj_id)
            elif kind == "link":
                db.delete_link(obj_id)
            st.session_state["uni_confirm_delete"] = None
            if kind == "universe" and st.session_state["uni_universe_id"] == obj_id:
                st.session_state["uni_universe_id"] = None
            if kind == "set" and st.session_state["uni_set_id"] == obj_id:
                st.session_state["uni_set_id"] = None
            if kind == "element" and st.session_state["uni_element_id"] == obj_id:
                st.session_state["uni_element_id"] = None
            st.rerun()
    with no_col:
        if st.button("Cancel", use_container_width=True, key="uni_confirm_no"):
            st.session_state["uni_confirm_delete"] = None
            st.rerun()
    return True


def request_delete(kind: str, obj_id: int, label: str) -> None:
    st.session_state["uni_confirm_delete"] = (kind, obj_id, label)
    st.rerun()


def render_breadcrumb(*crumbs: tuple[str, str, dict]) -> None:
    """Render the full path so far as square tap-to-navigate tiles, always
    starting with a fixed 'Universe' (top-level) tile. Each extra crumb is
    (unique_key, name, go_to_kwargs). Always lays out 4 columns so tile size
    stays constant regardless of how many crumbs are present; unused columns
    are left empty."""
    all_crumbs = [("home", "Universe", {})] + list(crumbs)
    cols = st.columns(4)
    for col, (key, name, nav_kwargs) in zip(cols, all_crumbs):
        with col:
            html = f"<div class='uni-tile'>{name}</div>"
            action = content_tile(html, key=f"crumb_{key}")
            if action == "open":
                go_to(**nav_kwargs)


def render_nav_row(name: str, key: str, delete_kind: str, delete_id: int, delete_label: str, **nav_kwargs) -> None:
    """A plain open/delete row for a Universe/Set/Element list. Native st.button
    (not content_tile) — a repeated list of iframe components caused visible
    pop-in/flicker as each row's iframe loaded, so lists use native widgets."""
    row = st.columns([5, 1])
    with row[0]:
        if st.button(name, key=f"{key}_open", use_container_width=True):
            go_to(**nav_kwargs)
    with row[1]:
        if st.button("🗑", key=f"{key}_del"):
            request_delete(delete_kind, delete_id, delete_label)


def render_universe_list() -> None:
    if render_delete_confirm():
        return

    render_breadcrumb()

    universes = db.list_universes()
    if not universes:
        st.info("No universes yet. Add one below.")
    for universe in universes:
        render_nav_row(
            universe["name"],
            key=f"uni_row_{universe['id']}",
            delete_kind="universe",
            delete_id=universe["id"],
            delete_label=universe["name"],
            universe_id=universe["id"],
        )

    with st.form("uni_add_universe_form", clear_on_submit=True):
        name = st.text_input("New Universe name")
        if st.form_submit_button("Add Universe") and name.strip():
            db.create_universe(name.strip())
            st.rerun()


def render_set_list(universe_id: int) -> None:
    if render_delete_confirm():
        return

    universe = db.get_universe(universe_id)
    render_breadcrumb((f"universe_{universe_id}", universe["name"], {"universe_id": universe_id}))

    sets = db.list_sets(universe_id)
    if not sets:
        st.info("No sets yet. Add one below.")
    for s in sets:
        render_nav_row(
            s["name"],
            key=f"set_row_{s['id']}",
            delete_kind="set",
            delete_id=s["id"],
            delete_label=s["name"],
            universe_id=universe_id,
            set_id=s["id"],
        )

    with st.form("uni_add_set_form", clear_on_submit=True):
        name = st.text_input("New Set name")
        if st.form_submit_button("Add Set") and name.strip():
            db.create_set(universe_id, name.strip())
            st.rerun()


def render_element_list(universe_id: int, set_id: int) -> None:
    if render_delete_confirm():
        return

    universe = db.get_universe(universe_id)
    the_set = db.get_set(set_id)
    render_breadcrumb(
        (f"universe_{universe_id}", universe["name"], {"universe_id": universe_id}),
        (f"set_{set_id}", the_set["name"], {"universe_id": universe_id, "set_id": set_id}),
    )

    elements = db.list_elements(set_id)
    if not elements:
        st.info("No elements yet. Add one below.")
    for element in elements:
        render_nav_row(
            element["name"],
            key=f"elem_row_{element['id']}",
            delete_kind="element",
            delete_id=element["id"],
            delete_label=element["name"],
            universe_id=universe_id,
            set_id=set_id,
            element_id=element["id"],
        )

    with st.form("uni_add_element_form", clear_on_submit=True):
        name = st.text_input("New Element name")
        if st.form_submit_button("Add Element") and name.strip():
            db.create_element(set_id, name.strip())
            st.rerun()


LINK_TYPES = {
    "calendar": {"icon": "📅", "title": "Calendar", "url_label": "Outlook event link (paste URL)"},
    "email": {"icon": "✉️", "title": "Email", "url_label": "Outlook email link (paste URL)"},
    "file": {"icon": "📄", "title": "Files", "url_label": "OneDrive share link (paste URL)"},
}
ADD_ICONS = {
    "note": (
        "#FFE082",
        "#FFA000",
        "<rect x='14' y='9' width='30' height='38' rx='4' fill='#FFFFFF' stroke='#000000' stroke-width='2.5'/>"
        "<path d='M37 9 L44 9 L44 16 Z' fill='#FFD54F' stroke='#000000' stroke-width='2' stroke-linejoin='round'/>"
        "<rect x='19' y='21' width='18' height='4' rx='2' fill='#FFA000' stroke='#000000' stroke-width='1.5'/>"
        "<rect x='19' y='29' width='18' height='4' rx='2' fill='#FFA000' stroke='#000000' stroke-width='1.5'/>"
        "<rect x='19' y='37' width='11' height='4' rx='2' fill='#FFA000' stroke='#000000' stroke-width='1.5'/>",
    ),
    "upload_photo": (
        "#A5D6A7",
        "#2E7D32",
        "<rect x='7' y='11' width='38' height='30' rx='5' fill='#FFFFFF' stroke='#000000' stroke-width='2.5'/>"
        "<circle cx='16' cy='19' r='3.2' fill='#FFEE58' stroke='#000000' stroke-width='1.5'/>"
        "<path d='M10 37 L20 25 L27 32 L34 23 L42 37 Z' fill='#2E7D32' stroke='#000000' stroke-width='2' "
        "stroke-linejoin='round'/>"
        "<circle cx='45' cy='39' r='10' fill='#66BB6A' stroke='#000000' stroke-width='2.5'/>"
        "<path d='M45 44 L45 34' stroke='#FFFFFF' stroke-width='2.5' stroke-linecap='round'/>"
        "<path d='M40 38 L45 33 L50 38' stroke='#FFFFFF' fill='none' stroke-width='2.5' "
        "stroke-linecap='round' stroke-linejoin='round'/>",
    ),
    "take_photo": (
        "#81D4FA",
        "#0277BD",
        "<rect x='21' y='8' width='16' height='8' rx='3' fill='#FFFFFF' stroke='#000000' stroke-width='2'/>"
        "<rect x='8' y='15' width='42' height='30' rx='6' fill='#FFFFFF' stroke='#000000' stroke-width='2.5'/>"
        "<circle cx='29' cy='31' r='11' fill='#0277BD' stroke='#000000' stroke-width='2.5'/>"
        "<circle cx='29' cy='31' r='6' fill='#81D4FA' stroke='#000000' stroke-width='1.5'/>"
        "<circle cx='42' cy='21' r='2.4' fill='#FFEE58' stroke='#000000' stroke-width='1.5'/>",
    ),
    "calendar": (
        "#FF8A65",
        "#E64A19",
        "<rect x='11' y='11' width='36' height='32' rx='4' fill='#FFFFFF' stroke='#000000' stroke-width='2.5'/>"
        "<path d='M11 15 a4 4 0 0 1 4 -4 h28 a4 4 0 0 1 4 4 v8 h-36 z' fill='#E64A19' "
        "stroke='#000000' stroke-width='2.5' stroke-linejoin='round'/>"
        "<rect x='18' y='5' width='4' height='10' rx='2' fill='#FFFFFF' stroke='#000000' stroke-width='1.5'/>"
        "<rect x='36' y='5' width='4' height='10' rx='2' fill='#FFFFFF' stroke='#000000' stroke-width='1.5'/>"
        "<circle cx='29' cy='33' r='7' fill='#FF8A65' stroke='#000000' stroke-width='2'/>"
        "<rect x='16' y='30' width='6' height='6' rx='1.5' fill='#FFCCBC' stroke='#000000' stroke-width='1.5'/>"
        "<rect x='36' y='30' width='6' height='6' rx='1.5' fill='#FFCCBC' stroke='#000000' stroke-width='1.5'/>",
    ),
    "email": (
        "#4DD0E1",
        "#00838F",
        "<path d='M9 27 L49 13 L37 47 L30 33 Z' fill='#FFFFFF' stroke='#000000' stroke-width='2.5' "
        "stroke-linejoin='round'/>"
        "<line x1='30' y1='33' x2='49' y2='13' stroke='#000000' stroke-width='2'/>",
    ),
    "file": (
        "#CE93D8",
        "#7B1FA2",
        "<path d='M13 12 a4 4 0 0 1 4 -4 h12 l8 8 v26 a4 4 0 0 1 -4 4 h-16 a4 4 0 0 1 -4 -4 z' "
        "fill='#FFFFFF' stroke='#000000' stroke-width='2.5' stroke-linejoin='round'/>"
        "<path d='M29 8 v7 a1 1 0 0 0 1 1 h7 z' fill='#E1BEE7' stroke='#000000' stroke-width='1.5' "
        "stroke-linejoin='round'/>"
        "<rect x='18' y='25' width='14' height='3' rx='1.5' fill='#CE93D8' stroke='#000000' stroke-width='1'/>"
        "<rect x='18' y='32' width='14' height='3' rx='1.5' fill='#CE93D8' stroke='#000000' stroke-width='1'/>"
        "<circle cx='39' cy='41' r='4.5' fill='#FFFFFF' stroke='#000000' stroke-width='1.5'/>"
        "<circle cx='49' cy='41' r='4.5' fill='#FFFFFF' stroke='#000000' stroke-width='1.5'/>"
        "<rect x='39' y='39' width='10' height='6' rx='3' fill='#FFFFFF' stroke='#000000' stroke-width='1.5'/>"
        "<circle cx='44' cy='39' r='6' fill='#FFFFFF' stroke='#000000' stroke-width='1.5'/>",
    ),
}
ADD_ORDER = ["note", "upload_photo", "take_photo", "calendar", "email", "file"]


def add_icon_svg(kind: str, glow: bool = False) -> str:
    grad_from, grad_to, glyph = ADD_ICONS[kind]
    grad_id = f"grad_{kind}"
    glow_style = "filter: drop-shadow(0 0 6px #FFFFFF) drop-shadow(0 0 6px #FFFFFF);" if glow else ""
    return (
        f"<svg width='56' height='56' viewBox='0 0 64 64' style='{glow_style}'>"
        f"<defs><linearGradient id='{grad_id}' x1='0%' y1='0%' x2='100%' y2='100%'>"
        f"<stop offset='0%' stop-color='{grad_from}'/><stop offset='100%' stop-color='{grad_to}'/>"
        f"</linearGradient></defs>"
        f"<rect x='8' y='8' width='56' height='56' rx='16' fill='#000000' opacity='0.5'/>"
        f"<rect x='0' y='0' width='56' height='56' rx='16' fill='url(#{grad_id})' "
        f"stroke='#000000' stroke-width='3'/>"
        f"<path d='M4 10 Q10 2 22 3 L17 15 Q8 15 4 21 Z' fill='#FFFFFF' opacity='0.4'/>"
        f"{glyph}"
        f"<path d='M48 8 L50 12 L54 14 L50 16 L48 20 L46 16 L42 14 L46 12 Z' "
        f"fill='#FFFFFF' stroke='#000000' stroke-width='1'/>"
        f"</svg>"
    )


def render_icon_grid(cols_per_row: int, cells: list) -> None:
    """Render `cells` (each a no-arg render function) in a grid, `cols_per_row` per row."""
    for i in range(0, len(cells), cols_per_row):
        row_cells = cells[i : i + cols_per_row]
        cols = st.columns(cols_per_row)
        for col, cell in zip(cols, row_cells):
            with col:
                cell()


def collect_tiles(element_id: int) -> list[dict]:
    tiles = []
    for note in db.list_notes(element_id):
        tiles.append(
            {
                "kind": "note",
                "id": note["id"],
                "created_at": note["created_at"],
                "label": note["body"][:40] + ("…" if len(note["body"]) > 40 else ""),
                "delete_label": note["body"][:30],
            }
        )
    for photo in db.list_photos(element_id):
        thumb_rel = db.get_or_create_thumbnail(photo)
        tiles.append(
            {
                "kind": "photo",
                "id": photo["id"],
                "created_at": photo["created_at"],
                "path": db.REPO_ROOT / photo["file_path"],
                "thumb_path": db.REPO_ROOT / thumb_rel,
                "caption": photo["caption"],
                "delete_label": photo["caption"] or "photo",
            }
        )
    for link_type, cfg in LINK_TYPES.items():
        for link in db.list_links(element_id, link_type=link_type):
            tiles.append(
                {
                    "kind": "link",
                    "id": link["id"],
                    "created_at": link["created_at"],
                    "icon": cfg["icon"],
                    "label": link["title"],
                    "url": link["url"],
                    "delete_label": link["title"],
                }
            )
    tiles.sort(key=lambda t: t["created_at"], reverse=True)
    return tiles


def photo_data_uri(path) -> str:
    mime, _ = mimetypes.guess_type(str(path))
    mime = mime or "image/jpeg"
    data = path.read_bytes()
    return f"data:{mime};base64,{base64.b64encode(data).decode('ascii')}"


def render_tile(tile: dict) -> None:
    key = f"tile_{tile['kind']}_{tile['id']}"
    if tile["kind"] == "photo":
        caption_html = f"<div class='uni-tile-caption'>{tile['caption']}</div>" if tile["caption"] else ""
        html = f"<div class='uni-tile-photo'><img src='{photo_data_uri(tile['thumb_path'])}'>{caption_html}</div>"
        action = content_tile(html, key=key)
        if action == "open":
            st.session_state["uni_viewing_photo_id"] = tile["id"]
            st.rerun()
        elif action == "delete":
            request_delete(tile["kind"], tile["id"], tile["delete_label"])
    elif tile["kind"] == "note":
        html = f"<div class='uni-tile'>{tile['label']}</div>"
        action = content_tile(html, key=key)
        if action == "open":
            st.session_state["uni_editing_note_id"] = tile["id"]
            st.rerun()
        elif action == "delete":
            request_delete("note", tile["id"], tile["delete_label"])
    else:  # link
        html = f"<div class='uni-tile'><span class='uni-tile-icon'>{tile['icon']}</span>{tile['label']}</div>"
        action = content_tile(html, key=key, url=tile["url"])
        if action == "delete":
            request_delete(tile["kind"], tile["id"], tile["delete_label"])


def render_note_editor(element_id: int) -> bool:
    """If a note is being edited, render the edit form and return True (caller should stop rendering)."""
    editing_id = st.session_state["uni_editing_note_id"]
    if not editing_id:
        return False
    note = next((n for n in db.list_notes(element_id) if n["id"] == editing_id), None)
    if note is None:
        st.session_state["uni_editing_note_id"] = None
        return False

    st.markdown("#### Edit Note")
    with st.form("uni_edit_note_form"):
        body = st.text_area("Note", value=note["body"])
        save_col, cancel_col = st.columns(2)
        with save_col:
            save = st.form_submit_button("Save", use_container_width=True)
        with cancel_col:
            cancel = st.form_submit_button("Cancel", use_container_width=True)
    if save and body.strip():
        db.update_note(editing_id, body.strip())
        st.session_state["uni_editing_note_id"] = None
        st.rerun()
    if cancel:
        st.session_state["uni_editing_note_id"] = None
        st.rerun()
    return True


def render_photo_viewer(element_id: int) -> bool:
    """If a photo is being viewed full-size, render it and return True (caller should stop rendering)."""
    viewing_id = st.session_state["uni_viewing_photo_id"]
    if not viewing_id:
        return False
    photo = next((p for p in db.list_photos(element_id) if p["id"] == viewing_id), None)
    if photo is None:
        st.session_state["uni_viewing_photo_id"] = None
        return False

    if st.button("← Close", key="uni_close_photo_viewer"):
        st.session_state["uni_viewing_photo_id"] = None
        st.rerun()
    st.image(str(db.REPO_ROOT / photo["file_path"]), caption=photo["caption"], use_container_width=True)
    return True


def render_add_note_form(element_id: int) -> None:
    with st.form("uni_add_note_form", clear_on_submit=True):
        body = st.text_area("New note")
        if st.form_submit_button("Add Note") and body.strip():
            db.add_note(element_id, body.strip())
            st.session_state["uni_add_mode"] = None
            st.rerun()


def render_upload_photo_form(element_id: int) -> None:
    with st.form("uni_upload_photo_form", clear_on_submit=True):
        uploaded_file = st.file_uploader("Upload photo", type=["png", "jpg", "jpeg", "gif", "webp"])
        caption = st.text_input("Caption (optional)")
        if st.form_submit_button("Save Photo") and uploaded_file is not None:
            db.add_photo(element_id, uploaded_file, caption.strip() or None)
            st.session_state["uni_add_mode"] = None
            st.rerun()


def render_take_photo_form(element_id: int) -> None:
    with st.form("uni_take_photo_form", clear_on_submit=True):
        camera_file = st.camera_input("Take a photo")
        caption = st.text_input("Caption (optional)")
        if st.form_submit_button("Save Photo") and camera_file is not None:
            db.add_photo(element_id, camera_file, caption.strip() or None)
            st.session_state["uni_add_mode"] = None
            st.rerun()


def render_add_link_form(element_id: int, link_type: str) -> None:
    cfg = LINK_TYPES[link_type]
    with st.form(f"uni_add_link_form_{link_type}", clear_on_submit=True):
        title = st.text_input("Title", key=f"uni_link_title_{link_type}")
        url = st.text_input(cfg["url_label"], key=f"uni_link_url_{link_type}")
        if st.form_submit_button(f"Add {cfg['title']} Link") and title.strip() and url.strip():
            db.add_link(element_id, link_type, title.strip(), url.strip())
            st.session_state["uni_add_mode"] = None
            st.rerun()


def render_element_detail(universe_id: int, set_id: int, element_id: int) -> None:
    if render_delete_confirm():
        return
    if render_note_editor(element_id):
        return
    if render_photo_viewer(element_id):
        return

    element = db.get_element(element_id)
    if element is None:
        go_to(universe_id=universe_id, set_id=set_id)
        return
    universe = db.get_universe(universe_id)
    the_set = db.get_set(set_id)

    render_breadcrumb(
        (f"universe_{universe_id}", universe["name"], {"universe_id": universe_id}),
        (f"set_{set_id}", the_set["name"], {"universe_id": universe_id, "set_id": set_id}),
        (
            f"element_{element_id}",
            element["name"],
            {"universe_id": universe_id, "set_id": set_id, "element_id": element_id},
        ),
    )

    st.markdown("---")
    tiles = collect_tiles(element_id)
    if not tiles:
        st.info("Nothing here yet. Add something below.")
    render_icon_grid(4, [lambda t=tile: render_tile(t) for tile in tiles])

    st.markdown("---")

    add_cols = st.columns(len(ADD_ORDER))
    for col, key in zip(add_cols, ADD_ORDER):
        with col:
            active = st.session_state["uni_add_mode"] == key
            if svg_button(add_icon_svg(key, glow=active), key=f"uni_add_btn_{key}", size=56):
                st.session_state["uni_add_mode"] = None if active else key
                st.rerun()

    mode = st.session_state["uni_add_mode"]
    if mode == "note":
        render_add_note_form(element_id)
    elif mode == "upload_photo":
        render_upload_photo_form(element_id)
    elif mode == "take_photo":
        render_take_photo_form(element_id)
    elif mode in LINK_TYPES:
        render_add_link_form(element_id, mode)


universe_id = st.session_state["uni_universe_id"]
set_id = st.session_state["uni_set_id"]
element_id = st.session_state["uni_element_id"]

if universe_id is None:
    render_universe_list()
elif set_id is None:
    render_set_list(universe_id)
elif element_id is None:
    render_element_list(universe_id, set_id)
else:
    render_element_detail(universe_id, set_id, element_id)
