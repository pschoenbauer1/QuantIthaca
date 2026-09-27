#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

mkdir -p ~/.config/systemd/user
cp "$SCRIPT_DIR/streamlit-apps.service" ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable --now streamlit-apps.service
loginctl enable-linger "$USER"

echo "Installed. Check status with: systemctl --user status streamlit-apps.service"
