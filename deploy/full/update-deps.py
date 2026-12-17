#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

import sys
from pathlib import Path

_STACK_ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(_STACK_ROOT))
sys.path.insert(0, str(_STACK_ROOT.parent))

from ops.cli import main

if __name__ == "__main__":
    raise SystemExit(main(_STACK_ROOT, "update-deps", sys.argv[1:]))
