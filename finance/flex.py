"""Parse Interactive Brokers Flex Query XML reports into DataFrames.

Works whether or not the query uses "Breakout by Day": rows from all statements are
combined and de-duplicated. Amounts called ``*_gbp`` are in the account's base currency,
converted with the rate IBKR reports on each row.
"""

from __future__ import annotations

import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

import pandas as pd

NAV_COLUMNS = ["accountId", "date", "cash", "stock", "total"]
FLOW_COLUMNS = ["accountId", "date", "amount_gbp", "kind"]
POSITION_COLUMNS = [
    "accountId", "conid", "symbol", "description", "listingExchange", "isin", "currency",
    "fxRateToBase", "reportDate", "position", "markPrice", "positionValue", "costBasisMoney",
    "fifoPnlUnrealized",
]
TRADE_COLUMNS = [
    "accountId", "transactionID", "tradeDate", "assetCategory", "conid", "symbol", "description",
    "buySell", "quantity", "tradePrice", "currency", "fxRateToBase", "netCash", "ibCommission",
]
CASH_COLUMNS = [
    "accountId", "transactionID", "reportDate", "settleDate", "type", "symbol", "description",
    "currency", "fxRateToBase", "amount",
]
TRANSFER_COLUMNS = ["accountId", "transactionID", "reportDate", "currency", "fxRateToBase",
                    "cashTransfer", "positionAmountInBase"]
ACCRUAL_COLUMNS = ["accountId", "conid", "symbol", "reportDate", "exDate", "payDate", "quantity",
                   "currency", "fxRateToBase", "netAmount"]

_NUMERIC = {
    "cash", "stock", "total", "fxRateToBase", "position", "markPrice", "positionValue",
    "costBasisMoney", "fifoPnlUnrealized", "quantity", "tradePrice", "netCash", "ibCommission",
    "amount", "cashTransfer", "positionAmountInBase", "netAmount",
}
_DATES = {"reportDate", "tradeDate", "settleDate", "exDate", "payDate"}


@dataclass(frozen=True)
class FlexReport:
    nav: pd.DataFrame
    positions: pd.DataFrame
    trades: pd.DataFrame
    cash: pd.DataFrame
    flows: pd.DataFrame
    accruals: pd.DataFrame
    account_labels: dict[str, str]


def _frame(root: ET.Element, tag: str, columns: list[str]) -> pd.DataFrame:
    df = pd.DataFrame([{c: e.get(c, "") for c in columns} for e in root.iter(tag)], columns=columns)
    for c in columns:
        if c in _NUMERIC:
            df[c] = pd.to_numeric(df[c], errors="coerce").astype(float)
        elif c in _DATES:
            df[c] = pd.to_datetime(df[c].str[:8], format="%Y%m%d", errors="coerce")
    return df


def _latest(df: pd.DataFrame, statement_ends: dict[str, pd.Timestamp]) -> pd.DataFrame:
    """Keep the snapshot rows dated on each account's final statement date."""
    return df[df["reportDate"] == df["accountId"].map(statement_ends)].reset_index(drop=True)


def parse_flex(path: str | Path) -> FlexReport:
    root = ET.parse(path).getroot()
    if root.tag != "FlexQueryResponse":
        raise ValueError(f"{path} is not a Flex Query report (root element is <{root.tag}>)")

    nav = _frame(root, "EquitySummaryByReportDateInBase",
                 ["accountId", "reportDate", "cash", "stock", "total"])
    nav = nav.rename(columns={"reportDate": "date"}).drop_duplicates(["accountId", "date"], keep="last")
    nav = nav.sort_values(["accountId", "date"])[NAV_COLUMNS].reset_index(drop=True)
    if nav.empty:
        raise ValueError("The report has no 'Net Asset Value (NAV) in Base' section")
    ends = nav.groupby("accountId")["date"].max().to_dict()

    trades = _frame(root, "Trade", TRADE_COLUMNS).drop_duplicates(["accountId", "transactionID"])
    trades["net_gbp"] = trades["netCash"] * trades["fxRateToBase"]

    cash = _frame(root, "CashTransaction", CASH_COLUMNS).drop_duplicates(["accountId", "transactionID"])
    cash["amount_gbp"] = cash["amount"] * cash["fxRateToBase"]

    transfers = _frame(root, "Transfer", TRANSFER_COLUMNS).drop_duplicates(["accountId", "transactionID"])
    transfers["amount_gbp"] = (
        transfers["cashTransfer"].fillna(0) * transfers["fxRateToBase"]
        + transfers["positionAmountInBase"].fillna(0)
    )
    deposits = cash[cash["type"] == "Deposits/Withdrawals"]
    flows = pd.concat([
        deposits.rename(columns={"reportDate": "date"}).assign(kind="Deposit / withdrawal"),
        transfers.rename(columns={"reportDate": "date"}).assign(kind="Transfer"),
    ])[FLOW_COLUMNS].sort_values("date").reset_index(drop=True)

    positions = _latest(_frame(root, "OpenPosition", POSITION_COLUMNS), ends)
    positions = positions.drop_duplicates(["accountId", "conid"])
    accruals = _latest(_frame(root, "OpenDividendAccrual", ACCRUAL_COLUMNS), ends)
    accruals["net_gbp"] = accruals["netAmount"] * accruals["fxRateToBase"]

    labels = {}
    for account in ends:
        is_isa = cash.loc[cash["accountId"] == account, "description"].str.contains(r"\bISA\b").any()
        labels[account] = f"{'ISA' if is_isa else 'Account'} ···{account[-4:]}"

    return FlexReport(nav, _add_gbp_pnl(positions, trades), trades.reset_index(drop=True),
                      cash.reset_index(drop=True), flows, accruals, labels)


def _add_gbp_pnl(positions: pd.DataFrame, trades: pd.DataFrame) -> pd.DataFrame:
    """Add base-currency value and P&L, split into price and currency effects.

    IBKR's unrealised P&L is in the holding's own currency, so it misses the currency move
    since purchase. The purchase cost in GBP comes from the trades, which is only possible
    when the report contains every purchase and there were no sales; otherwise the currency
    effect is left as NaN and the P&L covers the price move only.
    """
    df = positions.copy()
    df["value_gbp"] = df["positionValue"] * df["fxRateToBase"]
    df["price_pnl_gbp"] = df["fifoPnlUnrealized"] * df["fxRateToBase"]

    def cost(row: pd.Series) -> float:
        t = trades[(trades["accountId"] == row["accountId"]) & (trades["conid"] == row["conid"])]
        if (t["quantity"] < 0).any() or abs(t["quantity"].sum() - row["position"]) > 1e-6:
            return float("nan")
        return -t["net_gbp"].sum()

    df["cost_gbp"] = pd.Series([cost(r) for _, r in df.iterrows()], index=df.index, dtype=float)
    df["fx_pnl_gbp"] = df["value_gbp"] - df["cost_gbp"] - df["price_pnl_gbp"]
    df["pnl_gbp"] = df["price_pnl_gbp"] + df["fx_pnl_gbp"].fillna(0)
    df["cost_gbp"] = df["cost_gbp"].fillna(df["value_gbp"] - df["price_pnl_gbp"])
    return df


def performance(nav: pd.DataFrame, flows: pd.DataFrame) -> pd.DataFrame:
    """Daily value, money put in, gain and time-weighted return, summed over the given accounts.

    The first row is the opening balance. Flows count on the day they are booked and are
    treated as arriving at the end of it, so they never show up as a return.
    """
    df = nav.groupby("date")[["cash", "stock", "total"]].sum().sort_index()
    # A flow booked on a day without a valuation belongs to the next valuation day.
    df["flow"] = 0.0
    for date, amount in zip(flows["date"], flows["amount_gbp"]):
        i = df.index.searchsorted(date)
        if 0 < i < len(df):  # flows on the opening day are already in the opening balance
            df.iloc[i, df.columns.get_loc("flow")] += amount
    previous = df["total"].shift()
    daily = ((df["total"] - df["flow"]) / previous.where(previous > 0) - 1).fillna(0.0)
    df["money_in"] = df["total"].iloc[0] + df["flow"].cumsum()
    df["gain"] = df["total"] - df["money_in"]
    df["twr"] = (1 + daily).cumprod() - 1
    return df
