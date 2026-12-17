#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

import os
import sys
from collections.abc import Generator
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[1]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))
os.environ.setdefault("WXINFRA_ROOT", str(REPO_ROOT))

from wxinfra.check.pytest_hooks import install_skip_forbidden  # noqa: E402

from fixtures import Topology, topology  # noqa: E402

def pytest_configure(config: pytest.Config) -> None:
    install_skip_forbidden(config)

@pytest.fixture(autouse=True)
def reset_between_cases(topology: Topology) -> Generator[None, None, None]:

    yield
    topology.recover_proxy()
    topology.release_all()
    topology.set_policy([], True, 8)
