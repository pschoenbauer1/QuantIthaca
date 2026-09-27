"""Launch every Streamlit app defined in streamlit_apps.toml, each on its configured port."""

from __future__ import annotations

import signal
import subprocess
import sys

from run_streamlit_app import REPO_ROOT, load_apps

processes: list[subprocess.Popen] = []


def _shutdown(signum, frame) -> None:
    for process in processes:
        process.terminate()
    sys.exit(0)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, _shutdown)
    signal.signal(signal.SIGINT, _shutdown)

    apps = load_apps()
    for name, config in apps.items():
        app_path = REPO_ROOT / config["path"]
        port = config["port"]
        processes.append(
            subprocess.Popen(
                [sys.executable, "-m", "streamlit", "run", str(app_path), "--server.port", str(port)],
                cwd=REPO_ROOT,
            )
        )

    for process in processes:
        process.wait()
