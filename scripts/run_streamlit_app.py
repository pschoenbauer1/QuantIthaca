"""Launch a Streamlit app defined in streamlit_apps.toml by name."""

from __future__ import annotations

import argparse
import subprocess
import sys
import tomllib
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
CONFIG_PATH = REPO_ROOT / "streamlit_apps.toml"


def load_apps() -> dict:
    with open(CONFIG_PATH, "rb") as f:
        return tomllib.load(f)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app", help="App name as defined in streamlit_apps.toml")
    args = parser.parse_args()

    apps = load_apps()
    if args.app not in apps:
        raise SystemExit(f"Unknown app {args.app!r}. Known apps: {', '.join(apps)}")

    config = apps[args.app]
    app_path = REPO_ROOT / config["path"]
    port = config["port"]

    subprocess.run(
        [sys.executable, "-m", "streamlit", "run", str(app_path), "--server.port", str(port)],
        cwd=REPO_ROOT,
        check=True,
    )
