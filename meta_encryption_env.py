#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import os

E2E_META_ENCRYPTION_KEY: str = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="

def inject_test_meta_encryption_key() -> None:

    os.environ.setdefault("KAILASH_META_ENCRYPTION_KEY", E2E_META_ENCRYPTION_KEY)
