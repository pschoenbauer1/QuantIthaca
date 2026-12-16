from init import init

init()

import pandas as pd
import streamlit as st

from display import apply_full_width, editable_dataframe, show_dataframe
from finance.rlb_cashflows import (
    RLB_CASHFLOW_KEY_COLUMNS,
    allocate_booking_period,
    cashflows_to_pnl,
    enrich_cashflows,
    load_allocation_bu_rules,
    load_allocation_category_rules,
    read_rlb_cashflows_sql,
    read_rlb_pnl,
    rlb_cashflows_from_csv_to_neondb,
    save_rlb_cashflows_is_private,
    write_pnl,
)
from quantithaca.utils import dateutils as du


def _row_key(row):
    account_name, ref_date, group_idx = row
    return (account_name, du.to_date(ref_date), int(group_idx))


def _row_keys(df):
    return set(_row_key(row) for row in df[RLB_CASHFLOW_KEY_COLUMNS].itertuples(index=False, name=None))

st.set_page_config(page_title="RLB Cashflows", layout="wide")
apply_full_width()
st.title("RLB Cashflows")

tab_raw, tab_enriched, tab_add_pnl = st.tabs(["Raw", "Enriched", "Add P&L"])

with tab_raw:
    if st.button("Sync new transactions from CSV", key="sync_csv"):
        try:
            old_keys = _row_keys(st.session_state["raw_cashflows"]) if "raw_cashflows" in st.session_state else _row_keys(read_rlb_cashflows_sql())
            with st.spinner("Reading CSVs and writing new rows..."):
                added = rlb_cashflows_from_csv_to_neondb()
            st.session_state["sync_csv_message"] = f"Added {added or 0} new row(s)."
            st.session_state.pop("sync_csv_error", None)
            raw = read_rlb_cashflows_sql()
            st.session_state["raw_cashflows"] = raw
            st.session_state["new_row_keys"] = _row_keys(raw) - old_keys
        except Exception as exc:
            st.session_state["sync_csv_error"] = str(exc)
            st.session_state.pop("sync_csv_message", None)

    if st.session_state.get("sync_csv_error"):
        st.error(st.session_state["sync_csv_error"])
    if st.session_state.get("sync_csv_message"):
        st.success(st.session_state["sync_csv_message"])

    if st.button("Load raw cashflows", key="load_raw"):
        with st.spinner("Loading from database..."):
            st.session_state["raw_cashflows"] = read_rlb_cashflows_sql()
            st.session_state.pop("new_row_keys", None)

    if "raw_cashflows" in st.session_state:
        raw = st.session_state["raw_cashflows"]
        st.caption(f"{len(raw)} rows")

        new_row_keys = st.session_state.get("new_row_keys")
        highlight_mask = None
        if new_row_keys:
            highlight_mask = raw[RLB_CASHFLOW_KEY_COLUMNS].apply(
                lambda row: _row_key(tuple(row)) in new_row_keys, axis=1
            )
            st.caption(f"{len(new_row_keys)} new row(s) highlighted")

        show_dataframe(raw, height=1000, highlight_mask=highlight_mask)

with tab_enriched:
    if st.button("Load enriched cashflows", key="load_enriched"):
        with st.spinner("Loading and applying allocation rules..."):
            st.session_state["enriched_cashflows"] = enrich_cashflows()
            st.session_state["pnl_row_keys"] = _row_keys(read_rlb_pnl())
            st.session_state.pop("enrich_error", None)

    if "enriched_cashflows" in st.session_state:
        enriched = st.session_state["enriched_cashflows"]
        error_count = enriched["error"].notna().sum()
        st.caption(f"{len(enriched)} rows ({error_count} with errors)")

        pnl_row_keys = st.session_state.get("pnl_row_keys", set())
        enriched = enriched.copy()
        enriched["in_pnl"] = enriched[RLB_CASHFLOW_KEY_COLUMNS].apply(
            lambda row: _row_key(tuple(row)) in pnl_row_keys, axis=1
        )
        st.caption(f"{(~enriched['in_pnl']).sum()} row(s) not yet in P&L")

        edited = editable_dataframe(
            enriched,
            editable_cols=["is_private"],
            checkbox_cols=["is_private", "in_pnl"],
            height=1000,
            key="enriched_editor",
        )

        has_unsaved_edits = (
            enriched.reset_index(drop=True)["is_private"].astype(bool)
            != edited.reset_index(drop=True)["is_private"].astype(bool)
        ).any()

        if st.button(
            "Write P&L (incremental)",
            key="write_pnl_incremental",
            disabled=has_unsaved_edits,
        ):
            try:
                allocated = cashflows_to_pnl(enriched)
                inserted = write_pnl(allocated, mode="insert_incremental")
                st.session_state["pnl_row_keys"] = _row_keys(read_rlb_pnl())
                st.session_state["write_pnl_message"] = f"Inserted {inserted} new P&L row(s)."
                st.session_state.pop("write_pnl_error", None)
            except ValueError as exc:
                st.session_state["write_pnl_error"] = str(exc)
                st.session_state.pop("write_pnl_message", None)

        if st.button("Save is_private", key="save_is_private"):
            try:
                updated = save_rlb_cashflows_is_private(enriched, edited)
                st.session_state["enriched_cashflows"] = enrich_cashflows()
                st.session_state["save_is_private_message"] = f"Updated {updated} row(s)."
                st.session_state.pop("save_is_private_error", None)
            except ValueError as exc:
                st.session_state["save_is_private_error"] = str(exc)
                st.session_state.pop("save_is_private_message", None)

        if has_unsaved_edits:
            st.caption("Save or revert is_private changes before writing P&L.")

        if st.session_state.get("save_is_private_error"):
            st.error(st.session_state["save_is_private_error"])
        if st.session_state.get("save_is_private_message"):
            st.success(st.session_state["save_is_private_message"])
        if st.session_state.get("write_pnl_error"):
            st.error(st.session_state["write_pnl_error"])
        if st.session_state.get("write_pnl_message"):
            st.success(st.session_state["write_pnl_message"])

with tab_add_pnl:
    bu_options = [rule["bu"] for rule in load_allocation_bu_rules()]
    category_options = [rule["category"] for rule in load_allocation_category_rules()]

    account_name = st.text_input("Account name", help="e.g. RLB-CURRENT-01", key="add_pnl_account_name")
    ref_date = st.date_input("Ref date", key="add_pnl_ref_date")

    next_group_idx = 0
    if account_name:
        existing = {
            key[2]
            for key in _row_keys(read_rlb_pnl())
            if key[0] == account_name and key[1] == du.to_date(ref_date)
        }
        if existing:
            next_group_idx = max(existing) + 1
    st.caption(f"Next group idx for this account/date: {next_group_idx}")

    with st.form("add_pnl_form"):
        group_idx = next_group_idx
        st.caption(f"Group idx: {group_idx} (auto)")
        amount = st.number_input("Amount", step=0.01, format="%.2f")
        ccy = st.text_input("Currency", value="EUR")
        bu = st.selectbox("BU", bu_options)
        category = st.selectbox("Category", category_options)

        auto_year, auto_month = allocate_booking_period(ref_date)
        override_period = st.checkbox("Override booking period")
        if override_period:
            b_year = st.number_input("Booking year", value=auto_year, step=1)
            b_month = st.number_input("Booking month", min_value=1, max_value=12, value=auto_month, step=1)
        else:
            st.caption(f"Booking period: {auto_year}-{auto_month:02d}")
            b_year, b_month = auto_year, auto_month

        submitted = st.form_submit_button("Add P&L entry")

    if submitted:
        try:
            if not account_name:
                raise ValueError("Account name is required.")

            row = pd.DataFrame([{
                "account_name": account_name,
                "ref_date": ref_date,
                "group_idx": int(group_idx),
                "amount": float(amount),
                "ccy": ccy,
                "bu": bu,
                "b_year": int(b_year),
                "b_month": int(b_month),
                "category": category,
            }])
            write_pnl(row, mode="insert")
            st.session_state["pnl_row_keys"] = _row_keys(read_rlb_pnl())
            st.session_state["add_pnl_message"] = (
                f"Added P&L entry for {account_name} / {ref_date} / group {int(group_idx)}."
            )
            st.session_state.pop("add_pnl_error", None)
        except ValueError as exc:
            st.session_state["add_pnl_error"] = str(exc)
            st.session_state.pop("add_pnl_message", None)

    if st.session_state.get("add_pnl_error"):
        st.error(st.session_state["add_pnl_error"])
    if st.session_state.get("add_pnl_message"):
        st.success(st.session_state["add_pnl_message"])
