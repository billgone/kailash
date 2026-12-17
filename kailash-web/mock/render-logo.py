#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from pathlib import Path

from playwright.sync_api import sync_playwright

OUT: Path = Path(__file__).resolve().parent

def main() -> None:
    with sync_playwright() as p:
        browser = p.chromium.launch()
        try:
            page = browser.new_page(viewport={"width": 1600, "height": 800})
            page.goto(f"file://{OUT / 'logo-sheet.html'}")
            page.screenshot(path=str(OUT / "logo-sheet.png"), full_page=True)
            page.close()
        finally:
            browser.close()
    print("logo-sheet.png done")

if __name__ == "__main__":
    main()
