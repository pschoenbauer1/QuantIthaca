"""Shared startup for the Quantsseus dashboard's Streamlit pages."""

import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]


def init() -> None:
    """Add the repo root to sys.path so sibling projects (weather/, spotify/, news/) import cleanly."""
    repo_root_str = str(REPO_ROOT)
    if repo_root_str not in sys.path:
        sys.path.insert(0, repo_root_str)

    from dotenv import load_dotenv

    load_dotenv(REPO_ROOT / ".env")
