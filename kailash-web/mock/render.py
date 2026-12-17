#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

import socket
import subprocess
import time
from pathlib import Path

from playwright.sync_api import sync_playwright

HERE: Path = Path(__file__).resolve().parent
DIST: Path = HERE / "dist"

VIEWS: list[tuple[str, list[int]]] = [
    ("slots", [1920, 1440, 1280]),
    ("login", [1440]),
    ("probe", [1920, 1280]),
    ("acquire", [1920, 1280]),
    ("credentials", [1920, 1280]),
    ("profile", [1440]),
    ("categories", [1440, 1280]),
    ("users", [1440]),
    ("empty", [1440]),
]

def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return int(s.getsockname()[1])

def main() -> None:
    port: int = free_port()
    server = subprocess.Popen(
        ["python3", "-m", "http.server", str(port), "--bind", "127.0.0.1"],
        cwd=DIST, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    try:
        time.sleep(0.8)
        with sync_playwright() as p:
            browser = p.chromium.launch()
            try:
                for theme in ("dark", "light"):
                    for view, widths in VIEWS:
                        for width in widths:
                            page = browser.new_page(viewport={"width": width, "height": 720})
                            page.goto(f"http://127.0.0.1:{port}/?theme={theme}&view={view}")
                            page.wait_for_timeout(700)
                            name = f"arco-{theme}-{view}.png" if len(widths) == 1 else f"arco-{theme}-{view}-{width}.png"
                            page.screenshot(path=str(HERE / name))
                            page.close()
                            print(f"{name} done")
            finally:
                browser.close()
    finally:
        server.terminate()

if __name__ == "__main__":
    main()
