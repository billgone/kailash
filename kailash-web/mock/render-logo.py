#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

import sys
from pathlib import Path

from playwright.sync_api import sync_playwright

OUT: Path = Path(__file__).resolve().parent

def main() -> None:
    html = sys.argv[1] if len(sys.argv) > 1 else "logo-sheet.html"
    png = sys.argv[2] if len(sys.argv) > 2 else Path(html).with_suffix(".png").name
    with sync_playwright() as p:
        browser = p.chromium.launch()
        try:
            page = browser.new_page(viewport={"width": 1600, "height": 800})
            page.goto(f"file://{OUT / html}")
            page.screenshot(path=str(OUT / png), full_page=True)
            page.close()
        finally:
            browser.close()
    print(f"{png} done")

if __name__ == "__main__":
    main()
