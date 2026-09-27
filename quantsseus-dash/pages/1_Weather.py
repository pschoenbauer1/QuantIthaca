from init import init

init()

import importlib

import plotly.graph_objects as go
import streamlit as st

import weather.forecast
from svg_button import svg_button

importlib.reload(weather.forecast)
from weather.forecast import WEATHER_CODES, fetch_forecast

st.set_page_config(page_title="Weather", layout="wide")
st.markdown(
    """
    <style>
    [data-testid="stHeader"] { display: none; }
    [data-testid="stSidebar"] { display: none; }
    .block-container, .stMainBlockContainer { padding-top: 0.5rem; max-width: 100%; padding-left: 0.5rem; padding-right: 0.5rem; }
    .stApp { background-color: #000000; color: #FFFFFF; }
    div[data-testid="stButton"] button {
        width: 100%;
    }
    div[data-testid="stHorizontalBlock"] {
        flex-wrap: nowrap !important;
    }
    div[data-testid="stHorizontalBlock"] > div {
        min-width: 0;
    }
    [data-testid="stPlotlyChart"] {
        margin-top: -30px;
    }
    </style>
    <a href='/' target='_self' style='font-size: 0.9rem;'>&larr; Back</a>
    <div style='font-size: 1rem; font-weight: 600; margin: 0;'>Weather</div>
    """,
    unsafe_allow_html=True,
)

BASE_CITIES = {
    "London": {
        "query": "London",
        "icon": """
        <svg width="48" height="48" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
          <defs>
            <linearGradient id="londonBg" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stop-color="#283593"/>
              <stop offset="100%" stop-color="#1A237E"/>
            </linearGradient>
          </defs>
          <circle cx="50" cy="50" r="48" fill="url(#londonBg)"/>
          <rect x="42" y="35" width="16" height="45" rx="2" fill="#FFF8E1"/>
          <polygon points="42,35 50,18 58,35" fill="#FFE082"/>
          <circle cx="50" cy="45" r="7" fill="#1A237E" stroke="#FFE082" stroke-width="2"/>
          <line x1="50" y1="45" x2="50" y2="41" stroke="#FFE082" stroke-width="1.5"/>
          <line x1="50" y1="45" x2="53" y2="46" stroke="#FFE082" stroke-width="1.5"/>
          <rect x="34" y="80" width="32" height="6" rx="2" fill="#FFE082"/>
        </svg>
        """,
    },
    "Vienna": {
        "query": "Vienna",
        "icon": """
        <svg width="48" height="48" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
          <defs>
            <linearGradient id="viennaBg" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stop-color="#8E24AA"/>
              <stop offset="100%" stop-color="#6A1B9A"/>
            </linearGradient>
          </defs>
          <circle cx="50" cy="50" r="48" fill="url(#viennaBg)"/>
          <circle cx="50" cy="45" r="27" fill="none" stroke="#FFF8E1" stroke-width="3.5"/>
          <circle cx="50" cy="45" r="3" fill="#FFF8E1"/>
          <g stroke="#FFF8E1" stroke-width="1.5">
            <line x1="50" y1="45" x2="50" y2="18"/>
            <line x1="50" y1="45" x2="50" y2="72"/>
            <line x1="50" y1="45" x2="23" y2="45"/>
            <line x1="50" y1="45" x2="77" y2="45"/>
            <line x1="50" y1="45" x2="31" y2="26"/>
            <line x1="50" y1="45" x2="69" y2="64"/>
            <line x1="50" y1="45" x2="69" y2="26"/>
            <line x1="50" y1="45" x2="31" y2="64"/>
          </g>
          <g fill="#FFCA28">
            <rect x="46" y="14" width="8" height="7" rx="1.5"/>
            <rect x="65" y="41" width="8" height="7" rx="1.5"/>
            <rect x="27" y="41" width="8" height="7" rx="1.5"/>
          </g>
          <rect x="40" y="80" width="20" height="5" rx="1.5" fill="#4A148C"/>
        </svg>
        """,
    },
    "Raabs": {
        "query": "Raabs an der Thaya",
        "icon": """
        <svg width="48" height="48" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
          <defs>
            <linearGradient id="raabsBg" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stop-color="#43A047"/>
              <stop offset="100%" stop-color="#2E7D32"/>
            </linearGradient>
          </defs>
          <circle cx="50" cy="50" r="48" fill="url(#raabsBg)"/>
          <rect x="24" y="52" width="52" height="26" fill="#CFD8DC"/>
          <rect x="24" y="38" width="10" height="16" fill="#CFD8DC"/>
          <rect x="45" y="32" width="10" height="22" fill="#CFD8DC"/>
          <rect x="66" y="38" width="10" height="16" fill="#CFD8DC"/>
          <polygon points="45,32 50,22 55,32" fill="#B0BEC5"/>
          <rect x="46" y="65" width="8" height="13" fill="#455A64"/>
          <path d="M15 82 Q30 76 45 82 T75 82 T100 82 V95 H10 Z" fill="#4FC3F7"/>
        </svg>
        """,
    },
    "Schruns": {
        "query": "Schruns",
        "icon": """
        <svg width="48" height="48" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
          <defs>
            <linearGradient id="schrunsBg" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stop-color="#4FC3F7"/>
              <stop offset="100%" stop-color="#0288D1"/>
            </linearGradient>
          </defs>
          <circle cx="50" cy="50" r="48" fill="url(#schrunsBg)"/>
          <circle cx="72" cy="28" r="9" fill="#FFF176"/>
          <polygon points="8,82 35,35 52,60 68,32 92,82" fill="#ECEFF1"/>
          <polygon points="35,35 42,48 28,48" fill="#B3E5FC"/>
          <polygon points="68,32 74,43 62,43" fill="#B3E5FC"/>
        </svg>
        """,
    },
}


if "city" not in st.session_state:
    st.session_state["city"] = "London"

city = st.session_state["city"]

entries = list(BASE_CITIES.items())

for row_start in range(0, len(entries), 4):
    row = entries[row_start : row_start + 4]
    cols = st.columns(4)
    for offset, (name, info) in enumerate(row):
        idx = row_start + offset
        with cols[offset]:
            glow = "filter: drop-shadow(0 0 5px #FFCA28) drop-shadow(0 0 5px #FFCA28);" if name == city else ""
            badge = f"""
            <div style='display: flex; flex-direction: column; align-items: center; justify-content: center;'>
              <div style='{glow}'>{info['icon']}</div>
              <div style='font-size: 11px; color: #FFFFFF; margin-top: 2px;'>{name}</div>
            </div>
            """
            clicked = svg_button(badge, key=f"city_btn_{idx}", size=70)
            if clicked:
                st.session_state["city"] = name
                st.rerun()

city = st.session_state["city"]
data = fetch_forecast(BASE_CITIES[city]["query"])
hourly = data["hourly"]
daily = data["daily"]

fig = go.Figure()

fig.add_trace(
    go.Bar(x=hourly["time"], y=hourly["rain"], name="Rain (mm)", marker_color="#4FC3F7")
)

fig.add_trace(
    go.Bar(x=hourly["time"], y=hourly["snowfall"], name="Snowfall (cm)", marker_color="#ECEFF1")
)

fig.add_trace(
    go.Scatter(
        x=hourly["time"],
        y=hourly["temperature_2m"],
        mode="lines",
        name="Hourly",
        line=dict(color="red"),
        yaxis="y2",
    )
)

WEATHER_SYMBOLS = {
    0: "☀️", 1: "🌤️", 2: "⛅", 3: "☁️",
    45: "🌫️", 48: "🌫️",
    51: "🌦️", 53: "🌦️", 55: "🌦️",
    61: "🌧️", 63: "🌧️", 65: "🌧️",
    71: "🌨️", 73: "🌨️", 75: "🌨️",
    80: "🌦️", 81: "🌧️", 82: "⛈️",
    95: "⛈️", 96: "⛈️", 99: "⛈️",
}

daily_x = [f"{date}T12:00" for date in daily["time"]]
daily_mid = [(low + high) / 2 for low, high in zip(daily["temperature_2m_min"], daily["temperature_2m_max"])]
daily_symbols = [WEATHER_SYMBOLS.get(code, "❓") for code in daily["weathercode"]]
daily_hover = [
    f"{low:.0f}-{high:.0f}°C {WEATHER_CODES.get(code, 'Unknown')}"
    for low, high, code in zip(daily["temperature_2m_min"], daily["temperature_2m_max"], daily["weathercode"])
]
fig.add_trace(
    go.Scatter(
        x=daily_x,
        y=daily_mid,
        mode="markers+text",
        name="Daily range",
        text=daily_symbols,
        textposition="top center",
        textfont=dict(size=20),
        hovertext=daily_hover,
        hoverinfo="text",
        marker=dict(color="#FFCA28", size=8),
        yaxis="y2",
    )
)

for day in daily["time"][1:]:
    fig.add_vline(x=day, line_width=1, line_color="rgba(255, 255, 255, 0.3)")

fig.update_layout(
    title=f"Forecast for {data['display_name']}",
    xaxis=dict(dtick="D1", tickformat="%a %d"),
    yaxis=dict(title="Precipitation", side="right", showgrid=False),
    yaxis2=dict(title="°C", overlaying="y", side="left"),
    paper_bgcolor="#000000",
    plot_bgcolor="#000000",
    font_color="#FFFFFF",
    showlegend=True,
    legend=dict(orientation="h", y=-0.2),
)
st.plotly_chart(fig, use_container_width=True, config={"staticPlot": True})
