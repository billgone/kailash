#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import logging
import os
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent
os.environ.setdefault("WXINFRA_ROOT", str(REPO_ROOT))

from wxinfra.base.venvcheck import require_workspace_venv

require_workspace_venv(REPO_ROOT, "kailash/test-mixed-topology.py")

from wxinfra.base import process
from wxinfra.base.logging import setup as log_setup

from meta_encryption_env import inject_test_meta_encryption_key

LOGS_DIR = REPO_ROOT / "logs"
log = logging.getLogger("wxinfra")

def main() -> int:
    parser = argparse.ArgumentParser(prog="test-mixed-topology.py")
    parser.add_argument("--keep-stack", action="store_true", help="keep the standalone stack and the 600-mode runtime config after the run for troubleshooting")
    options, pytest_args = parser.parse_known_args(sys.argv[1:])
    inject_test_meta_encryption_key()
    log_file = log_setup("test-mixed-topology", LOGS_DIR)
    log.info("[test-mixed-topology] logs written to: %s", log_file)
    os.environ["MIXED_KEEP_STACK"] = "1" if options.keep_stack else "0"
    os.environ.setdefault(
        "WXINFRA_SKIP_FORBIDDEN_WHITELIST", str(REPO_ROOT / "skip-forbidden-whitelist.txt")
    )

    has_file: bool = any(not a.startswith("-") and a.endswith(".py") for a in pytest_args)
    targets: list[str] = [] if has_file else ["mixed-topology/"]
    result = process.run(
        [sys.executable, "-m", "pytest", *targets, "-v", *pytest_args],
        proc_name="mixed-topology",
        cwd=REPO_ROOT,
        check=False,
        log_file=LOGS_DIR / "test-mixed-topology.pytest.log",
    )
    if options.keep_stack:
        log.info(
            "[test-mixed-topology] stack kept; cleanup: cd mixed-topology && "
            "docker compose --project-name kailash-mixed-topology --env-file runtime/images.env "
            "--env-file runtime/.env.runtime down --remove-orphans --volumes"
        )
    return result.returncode

if __name__ == "__main__":
    sys.exit(main())
