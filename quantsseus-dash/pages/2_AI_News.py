import json
from pathlib import Path

from init import init

init()

import streamlit as st

NEWS_PATH = Path(__file__).resolve().parents[2] / "ai-news-feed" / "ai_news.json"

st.set_page_config(page_title="AI News", layout="wide")
st.markdown(
    """
    <style>
    [data-testid="stHeader"] { display: none; }
    [data-testid="stSidebar"] { display: none; }
    .block-container, .stMainBlockContainer { padding-top: 0.5rem; max-width: 100%; }
    .stApp { background-color: #000000; color: #FFFFFF; }
    a { color: #FFCA28; }
    </style>
    <a href='/' target='_self' style='font-size: 0.9rem;'>&larr; Back</a>
    <div style='font-size: 1rem; font-weight: 600; margin: 0;'>AI &amp; Robotics News</div>
    """,
    unsafe_allow_html=True,
)

if not NEWS_PATH.exists():
    st.write("No news synced yet.")
else:
    data = json.loads(NEWS_PATH.read_text())
    items = data.get("items", [])
    if not items:
        st.write("No news synced yet.")
    else:
        if data.get("generated_at"):
            st.markdown(
                f"<span style='font-size: 0.8rem; color: #999999;'>Updated {data['generated_at']}</span>",
                unsafe_allow_html=True,
            )
        for item in items:
            st.markdown(f"**[{item['headline']}]({item['url']})**")
            if item.get("summary"):
                st.markdown(item["summary"])
            meta = item.get("source") or ""
            if item.get("published_at"):
                meta = f"{meta} · {item['published_at']}" if meta else item["published_at"]
            if meta:
                st.markdown(f"<span style='font-size: 0.8rem; color: #999999;'>{meta}</span>", unsafe_allow_html=True)
            st.markdown("---")
