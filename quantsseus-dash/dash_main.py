from init import init

init()

import streamlit as st

WEATHER_LOGO_SVG = """
<svg width="160" height="160" viewBox="0 0 160 160" xmlns="http://www.w3.org/2000/svg">
  <g stroke="#FFCA28" stroke-width="8" stroke-linecap="round">
    <line x1="80" y1="10" x2="80" y2="26"/>
    <line x1="80" y1="134" x2="80" y2="150"/>
    <line x1="10" y1="80" x2="26" y2="80"/>
    <line x1="134" y1="80" x2="150" y2="80"/>
    <line x1="30" y1="30" x2="41" y2="41"/>
    <line x1="119" y1="119" x2="130" y2="130"/>
    <line x1="130" y1="30" x2="119" y2="41"/>
    <line x1="41" y1="119" x2="30" y2="130"/>
  </g>
  <circle cx="80" cy="80" r="46" fill="#FFCA28"/>
  <g fill="#212121">
    <rect x="45" y="70" width="26" height="16" rx="8"/>
    <rect x="89" y="70" width="26" height="16" rx="8"/>
    <rect x="71" y="75" width="18" height="4"/>
  </g>
  <path d="M58 98 Q80 118 102 98" stroke="#212121" stroke-width="5" fill="none" stroke-linecap="round"/>
</svg>
"""

ROBOT_LOGO_SVG = """
<svg width="160" height="160" viewBox="0 0 160 160" xmlns="http://www.w3.org/2000/svg">
  <line x1="80" y1="20" x2="80" y2="35" stroke="#90A4AE" stroke-width="6"/>
  <circle cx="80" cy="15" r="8" fill="#EF5350"/>
  <rect x="35" y="35" width="90" height="80" rx="16" fill="#78909C"/>
  <rect x="20" y="55" width="15" height="30" rx="6" fill="#78909C"/>
  <rect x="125" y="55" width="15" height="30" rx="6" fill="#78909C"/>
  <circle cx="60" cy="70" r="10" fill="#FFFFFF"/>
  <circle cx="100" cy="70" r="10" fill="#FFFFFF"/>
  <circle cx="60" cy="70" r="4" fill="#212121"/>
  <circle cx="100" cy="70" r="4" fill="#212121"/>
  <rect x="55" y="95" width="50" height="8" rx="4" fill="#FFFFFF"/>
</svg>
"""

MASTERMIND_LOGO_SVG = """
<svg width="160" height="160" viewBox="0 0 160 160" xmlns="http://www.w3.org/2000/svg">
  <rect x="10" y="10" width="140" height="140" rx="20" fill="#37474F"/>
  <circle cx="50" cy="65" r="15" fill="#E53935"/>
  <circle cx="90" cy="65" r="15" fill="#FDD835"/>
  <circle cx="50" cy="100" r="15" fill="#1E88E5"/>
  <circle cx="90" cy="100" r="15" fill="#43A047"/>
  <circle cx="122" cy="60" r="6" fill="#FFFFFF"/>
  <circle cx="122" cy="78" r="6" fill="#212121"/>
</svg>
"""

UNIVERSE_LOGO_SVG = """
<svg width="160" height="160" viewBox="0 0 160 160" xmlns="http://www.w3.org/2000/svg">
  <circle cx="80" cy="80" r="70" fill="#0D1B2A"/>
  <ellipse cx="80" cy="80" rx="60" ry="24" fill="none" stroke="#7E57C2" stroke-width="3"/>
  <ellipse cx="80" cy="80" rx="60" ry="24" fill="none" stroke="#7E57C2" stroke-width="3" transform="rotate(60 80 80)"/>
  <ellipse cx="80" cy="80" rx="60" ry="24" fill="none" stroke="#7E57C2" stroke-width="3" transform="rotate(120 80 80)"/>
  <circle cx="80" cy="80" r="14" fill="#FFCA28"/>
  <circle cx="140" cy="80" r="6" fill="#B39DDB"/>
  <circle cx="41" cy="46" r="5" fill="#B39DDB"/>
  <circle cx="41" cy="114" r="5" fill="#B39DDB"/>
</svg>
"""

st.set_page_config(page_title="Quantsseus Dashboard", layout="wide")
st.markdown(
    """
    <style>
    [data-testid="stHeader"] { display: none; }
    [data-testid="stSidebar"] { display: none; }
    .block-container { padding-top: 0.5rem; }
    .stApp { background-color: #000000; color: #FFFFFF; }
    div[data-testid="stHorizontalBlock"] {
        flex-wrap: nowrap !important;
    }
    div[data-testid="stHorizontalBlock"] > div {
        min-width: 0;
    }
    </style>
    <div style='font-size: 1rem; font-weight: 600; margin: 0;'>Quantsseus Dashboard</div>
    """,
    unsafe_allow_html=True,
)

row1_col1, row1_col2 = st.columns(2)
row2_col1, row2_col2 = st.columns(2)

with row1_col1:
    st.markdown(
        f"<div style='text-align: center'><a href='/Weather' target='_self'>{WEATHER_LOGO_SVG}</a></div>",
        unsafe_allow_html=True,
    )

with row1_col2:
    st.markdown(
        f"<div style='text-align: center'><a href='/AI_News' target='_self'>{ROBOT_LOGO_SVG}</a></div>",
        unsafe_allow_html=True,
    )

with row2_col1:
    st.markdown(
        f"<div style='text-align: center'><a href='/Mastermind' target='_self'>{MASTERMIND_LOGO_SVG}</a></div>",
        unsafe_allow_html=True,
    )

with row2_col2:
    st.markdown(
        f"<div style='text-align: center'><a href='/Universe' target='_self'>{UNIVERSE_LOGO_SVG}</a></div>",
        unsafe_allow_html=True,
    )
