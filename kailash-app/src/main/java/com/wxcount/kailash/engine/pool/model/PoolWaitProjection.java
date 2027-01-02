/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.model;

import java.time.Instant;

public interface PoolWaitProjection {
  String getInstanceName();

  PgPoolResourceState getState();

  Instant getMinWaitSince();
}
