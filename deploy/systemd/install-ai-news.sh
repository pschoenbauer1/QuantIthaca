#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

mkdir -p ~/.config/systemd/user
cp "$SCRIPT_DIR/ai-news-sync.service" ~/.config/systemd/user/
cp "$SCRIPT_DIR/ai-news-sync.timer" ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable --now ai-news-sync.timer
loginctl enable-linger "$USER"

echo "Installed. Check status with: systemctl --user list-timers ai-news-sync.timer"
echo "Run once manually with: systemctl --user start ai-news-sync.service"
