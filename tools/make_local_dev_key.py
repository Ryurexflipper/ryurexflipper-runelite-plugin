"""Moved: the local API key is now made in the desktop app (Settings > General > Local API key).

This wrapper calls the same code, app/backend/local_api_key.py in the GUI, for anyone who still runs it from WSL:
    python3 apps/ryurex-v3/runelite-plugin/tools/make_local_dev_key.py
The key is registered with the LOCAL engine only and saved to ~/.ryurex/local-api-key (override: RYUREX_LOCAL_KEY_FILE).
"""
from __future__ import annotations

import sys
from pathlib import Path

GUI_DIR = Path(__file__).resolve().parents[2] / "gui"
sys.path.insert(0, str(GUI_DIR))

from app.backend import local_api_key  # noqa: E402

if __name__ == "__main__":
    local_api_key.make_key()
    print(f"Registered hash in {local_api_key.DEFAULT_REGISTRY}")
    print(f"Raw key saved to {local_api_key.default_key_file()} (paste it into the plugin; do not share it)")
