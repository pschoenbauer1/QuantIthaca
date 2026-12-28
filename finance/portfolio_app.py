"""Streamlit view of an Interactive Brokers Flex Query report.

Run locally only - it shows account data and has no login:

    streamlit run finance/portfolio_app.py --server.address 127.0.0.1
"""

from __future__ import annotations

import sys
from pathlib import Path

import pandas as pd
import plotly.graph_objects as go
import streamlit as st

REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from finance.flex import FlexReport, parse_flex, performance  # noqa: E402

FLEX_DIR = REPO_ROOT / "data" / "flex"
ALL_ACCOUNTS = "All accounts"
PERIODS = {"1M": 1, "3M": 3, "6M": 6, "All": None}

st.set_page_config(page_title="Portfolio", layout="wide")
st.markdown("<style>.block-container{padding-top:2.5rem;max-width:1200px}</style>",
            unsafe_allow_html=True)

# A theme fixed in .streamlit/config.toml wins; st.context reports the system setting regardless.
DARK = (st.get_option("theme.base") or st.context.theme.type) == "dark"
BLUE, ORANGE, RED = ("#338ced", "#e76624", "#eb6263") if DARK else ("#257de0", "#f47230", "#ec4647")
INK, MUTED, GRID, AXIS = (
    ("#efefef", "#9c9c9c", "#303030", "#474747") if DARK
    else ("#191919", "#666666", "#e7e7e7", "#c2c2c2")
)
SURFACE = "#0e1117" if DARK else "#ffffff"


@st.cache_data(show_spinner="Reading report…")
def load(path: str, mtime: float) -> FlexReport:
    return parse_flex(path)


def money(x: float, decimals: int = 0) -> str:
    x = round(x, decimals) + 0.0
    return f"{'-' if x < 0 else ''}£{abs(x):,.{decimals}f}"


def signed(x: float) -> str:
    return ("+" if round(x) > 0 else "") + money(x)


def style(fig: go.Figure, height: int, legend: bool = False) -> go.Figure:
    fig.update_layout(
        height=height, margin=dict(l=0, r=10, t=30 if legend else 10, b=0),
        paper_bgcolor="rgba(0,0,0,0)", plot_bgcolor="rgba(0,0,0,0)",
        font=dict(family='"Source Sans", system-ui, -apple-system, "Segoe UI", sans-serif', color=MUTED, size=13),
        hoverlabel=dict(bgcolor=SURFACE, bordercolor=AXIS, font_color=INK),
        showlegend=legend, legend=dict(orientation="h", x=0, y=1.02, yanchor="bottom"),
        dragmode=False,
    )
    fig.update_xaxes(gridcolor=GRID, linecolor=AXIS, zeroline=False, automargin=True)
    fig.update_yaxes(gridcolor=GRID, linecolor=AXIS, zeroline=False, automargin=True)
    return fig


def show(fig: go.Figure, key: str) -> None:
    st.plotly_chart(fig, theme=None, key=key, config={"displayModeBar": False})


def bars(df: pd.DataFrame, column: str, text: list[str], hover: list[str], colors) -> go.Figure:
    fig = go.Figure(go.Bar(
        x=df[column], y=df["symbol"], orientation="h", marker=dict(color=colors, cornerradius=4),
        text=text, textposition="outside", textfont_color=INK, cliponaxis=False,
        hovertext=hover, hoverinfo="text",
    ))
    style(fig, 36 * len(df) + 20)
    low, high = min(df[column].min(), 0), max(df[column].max(), 0)
    pad = (high - low) * 0.18 or 1
    fig.update_xaxes(visible=False, range=[low - pad if low < 0 else 0, high + pad])
    fig.update_yaxes(autorange="reversed", showgrid=False, tickfont_color=INK)
    fig.update_layout(bargap=0.4)
    return fig


# --- Report and filters ------------------------------------------------------------------
files = sorted(FLEX_DIR.glob("*.xml"), key=lambda p: p.stat().st_mtime, reverse=True)
if not files:
    st.info(f"No Flex reports found. Save the XML file in {FLEX_DIR}.")
    st.stop()

st.title("Portfolio")
file = files[0]
if len(files) > 1:
    file = st.selectbox("Report", files, format_func=lambda p: p.name)
try:
    report = load(str(file), file.stat().st_mtime)
except Exception as e:  # malformed or incomplete export
    st.error(f"Could not read {file.name}: {e}")
    st.stop()

left, right = st.columns([2, 1])
labels = {v: k for k, v in report.account_labels.items()}
options = [ALL_ACCOUNTS, *labels] if len(labels) > 1 else list(labels)
choice = left.segmented_control("Account", options, default=options[0], required=True)
period = right.segmented_control("Period", list(PERIODS), default="All", required=True)
accounts = list(labels.values()) if choice == ALL_ACCOUNTS else [labels[choice]]


def mine(df: pd.DataFrame) -> pd.DataFrame:
    return df[df["accountId"].isin(accounts)].copy()


nav, flows = mine(report.nav), mine(report.flows)
end = nav["date"].max()
if PERIODS[period]:
    # Open on the last valuation at or before the start, so the first day's move counts.
    start = end - pd.DateOffset(months=PERIODS[period])
    earlier = nav.loc[nav["date"] <= start, "date"]
    nav = nav[nav["date"] >= (earlier.max() if len(earlier) else nav["date"].min())]
perf = performance(nav, flows)
opening, last = perf.index[0], perf.iloc[-1]

cash = mine(report.cash)
income = cash[cash["type"].isin([
    "Dividends", "Payment In Lieu Of Dividends", "Withholding Tax", "Broker Interest Received",
]) & (cash["reportDate"] > opening)]
income = income.assign(kind=income["type"].map(
    lambda t: "Interest" if t == "Broker Interest Received" else "Dividends"))

st.caption(f"Values in GBP at close on {end:%d %b %Y}. Period starts from the close on {opening:%d %b %Y}.")

tiles = st.columns(5)
tiles[0].metric("Total value", money(last["total"]))
tiles[1].metric("Gain in period", signed(last["gain"]),
                help="Change in value minus deposits and transfers in. Includes dividends, "
                     "interest, currency moves and fees.")
tiles[2].metric("Return in period", f"{last['twr']:+.1%}",
                help="Time-weighted: the size and timing of deposits don't affect it.")
tiles[3].metric("Dividends and interest", money(income["amount_gbp"].sum()))
tiles[4].metric("Cash", money(last["cash"]))

overview, holdings_tab, income_tab, activity = st.tabs(["Overview", "Holdings", "Income", "Activity"])

# --- Overview ----------------------------------------------------------------------------
with overview:
    st.subheader("Value against money put in")
    fig = go.Figure()
    fig.add_scatter(x=perf.index, y=perf["total"], name="Portfolio value",
                    line=dict(color=BLUE, width=2), hovertemplate="£%{y:,.0f}")
    fig.add_scatter(x=perf.index, y=perf["money_in"], name="Money put in",
                    line=dict(color=ORANGE, width=2, shape="hv"), hovertemplate="£%{y:,.0f}")
    style(fig, 340, legend=True).update_layout(hovermode="x unified")
    fig.update_yaxes(tickprefix="£", tickformat="~s")
    fig.update_xaxes(showgrid=False, hoverformat="%d %b %Y")
    show(fig, "value")
    st.caption("Money put in = opening value plus net deposits and transfers. "
               "The gap between the lines is your gain or loss.")

    st.subheader("Return, excluding deposits")
    fig = go.Figure(go.Scatter(x=perf.index, y=perf["twr"], line=dict(color=BLUE, width=2),
                               name="Return", hovertemplate="%{y:+.2%}<extra></extra>"))
    style(fig, 240).update_layout(hovermode="x unified")
    fig.add_hline(y=0, line=dict(color=AXIS, width=1))
    fig.update_yaxes(tickformat="+.1~%")
    fig.update_xaxes(showgrid=False, hoverformat="%d %b %Y")
    show(fig, "twr")
    st.caption("Cash counts too, so uninvested money dampens the return.")

# --- Holdings ----------------------------------------------------------------------------
with holdings_tab:
    pos = mine(report.positions)
    if pos.empty:
        st.info("No open positions.")
    else:
        fx_known = pos["fx_pnl_gbp"].notna().all()
        held = pos.groupby("conid").agg(
            symbol=("symbol", "first"), name=("description", "first"),
            exchange=("listingExchange", "first"), currency=("currency", "first"),
            position=("position", "sum"), price=("markPrice", "first"),
            value=("value_gbp", "sum"), cost=("cost_gbp", "sum"), pnl=("pnl_gbp", "sum"),
            price_pnl=("price_pnl_gbp", "sum"), fx_pnl=("fx_pnl_gbp", "sum"),
        ).reset_index(drop=True)
        held["weight"] = held["value"] / last["total"]
        held["pnl_pct"] = held["pnl"] / held["cost"]
        held["fx_pnl"] = held["fx_pnl"].round(2) + 0.0  # avoid showing "-0"
        held = held.sort_values("value", ascending=False)

        a, b = st.columns(2, gap="large")
        with a:
            st.subheader("Value")
            show(bars(held, "value", [f"{w:.0%}" for w in held["weight"]],
                      [f"<b>{r.symbol}</b> {r.name_}<br>{money(r.value)} · {r.weight:.1%}"
                       for r in held.rename(columns={"name": "name_"}).itertuples()], BLUE), "weights")
            st.caption("Labels show the share of total value, including cash.")
        with b:
            st.subheader("Unrealised gain or loss")
            ranked = held.sort_values("pnl", ascending=False)
            show(bars(ranked, "pnl", [signed(x) for x in ranked["pnl"]],
                      [f"<b>{r.symbol}</b> {signed(r.pnl)} ({r.pnl_pct:+.1%})<br>"
                       f"Price {signed(r.price_pnl)} · Currency {signed(r.fx_pnl)}"
                       for r in ranked.itertuples()],
                      [BLUE if x >= 0 else RED for x in ranked["pnl"]]), "pnl")
            st.caption("In GBP since purchase, including currency moves. Excludes dividends."
                       if fx_known else
                       "In GBP since purchase. Currency moves are missing for holdings whose "
                       "purchases aren't all in this report.")

        st.dataframe(
            held[["symbol", "name", "exchange", "currency", "position", "price", "value", "weight",
                  "cost", "price_pnl", "fx_pnl", "pnl", "pnl_pct"]]
            .assign(weight=lambda d: d["weight"] * 100, pnl_pct=lambda d: d["pnl_pct"] * 100),
            hide_index=True, height="content",
            column_config={
                "symbol": "Symbol", "name": "Name", "exchange": "Exchange", "currency": "Currency",
                "position": st.column_config.NumberColumn("Units", format="localized"),
                "price": st.column_config.NumberColumn("Price", format="%.2f", help="In the listing currency"),
                "value": st.column_config.NumberColumn("Value £", format="%,.0f"),
                "weight": st.column_config.NumberColumn("Weight", format="%.1f%%"),
                "cost": st.column_config.NumberColumn("Cost £", format="%,.0f"),
                "price_pnl": st.column_config.NumberColumn("From price £", format="%,.0f"),
                "fx_pnl": st.column_config.NumberColumn("From currency £", format="%,.0f"),
                "pnl": st.column_config.NumberColumn("Total gain £", format="%,.0f"),
                "pnl_pct": st.column_config.NumberColumn("Gain %", format="%.1f%%"),
            },
        )

# --- Income ------------------------------------------------------------------------------
with income_tab:
    st.subheader("Dividends and interest by month")
    if income.empty:
        st.info("No income in this period.")
    else:
        monthly = income.pivot_table(index=income["reportDate"].dt.to_period("M"), columns="kind",
                                     values="amount_gbp", aggfunc="sum", fill_value=0.0)
        monthly = monthly.reindex(pd.period_range(monthly.index.min(), end.to_period("M"), freq="M"),
                                  fill_value=0.0)
        fig = go.Figure()
        for kind, color in (("Dividends", BLUE), ("Interest", ORANGE)):
            if kind in monthly:
                fig.add_bar(x=monthly.index.strftime("%b %y"), y=monthly[kind], name=kind,
                            width=0.35, marker=dict(color=color, line=dict(color=SURFACE, width=2)),
                            hovertemplate="£%{y:,.2f}")
        style(fig, 300, legend=True).update_layout(barmode="stack", hovermode="x unified")
        fig.update_yaxes(tickprefix="£", tickformat=",.0f")
        fig.update_xaxes(showgrid=False, type="category")
        show(fig, "income")

        lending = income["description"].str.contains("SYEP")  # Stock Yield Enhancement Program
        interest = lending.map({True: "Stock lending", False: "Cash balances"})
        by_source = income.assign(source=income["symbol"].where(income["kind"] == "Dividends", interest))
        st.dataframe(
            by_source.groupby(["source", "kind"], as_index=False)["amount_gbp"].sum()
            .sort_values("amount_gbp", ascending=False),
            hide_index=True, height="content",
            column_config={"source": "Source", "kind": "Type",
                           "amount_gbp": st.column_config.NumberColumn("Received £", format="%,.2f")},
        )
        st.caption("Converted at the rate on each payment date. Accumulating funds reinvest their "
                   "income, so they don't appear here.")

    upcoming = mine(report.accruals)
    if not upcoming.empty:
        st.subheader("Declared, not yet paid")
        st.dataframe(
            upcoming[["symbol", "exDate", "payDate", "quantity", "netAmount", "currency", "net_gbp"]],
            hide_index=True, height="content",
            column_config={
                "symbol": "Symbol", "exDate": st.column_config.DateColumn("Ex-date", format="D MMM YYYY"),
                "payDate": st.column_config.DateColumn("Pay date", format="D MMM YYYY"),
                "quantity": st.column_config.NumberColumn("Units", format="localized"),
                "netAmount": st.column_config.NumberColumn("Amount", format="%,.2f"),
                "currency": "Currency", "net_gbp": st.column_config.NumberColumn("≈ £", format="%,.2f"),
            },
        )

# --- Activity ----------------------------------------------------------------------------
with activity:
    trades = mine(report.trades)
    trades = trades[trades["tradeDate"] > opening].assign(account=lambda d: d["accountId"].map(report.account_labels))
    date = st.column_config.DateColumn("Date", format="D MMM YYYY")

    st.subheader("Trades")
    with_fx = st.toggle("Include currency conversions", value=False)
    if not with_fx:
        trades = trades[trades["assetCategory"] != "CASH"]
    st.dataframe(
        trades.sort_values("tradeDate", ascending=False)[
            ["tradeDate", "account", "symbol", "buySell", "quantity", "tradePrice", "currency", "net_gbp"]],
        hide_index=True,
        column_config={
            "tradeDate": date, "account": "Account", "symbol": "Symbol", "buySell": "Side",
            "quantity": st.column_config.NumberColumn("Quantity", format="localized"),
            "tradePrice": st.column_config.NumberColumn("Price", format="%.4f"), "currency": "Currency",
            "net_gbp": st.column_config.NumberColumn("Net cash £", format="%,.2f", help="After commission"),
        },
    )

    st.subheader("Deposits and transfers")
    moved = flows[flows["date"] > opening].assign(account=lambda d: d["accountId"].map(report.account_labels))
    st.dataframe(
        moved.sort_values("date", ascending=False)[["date", "account", "kind", "amount_gbp"]],
        hide_index=True,
        column_config={"date": date, "account": "Account", "kind": "Type",
                       "amount_gbp": st.column_config.NumberColumn("Amount £", format="%,.2f")},
    )
