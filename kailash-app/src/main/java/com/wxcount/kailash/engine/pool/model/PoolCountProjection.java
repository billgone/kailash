/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.model;

public interface PoolCountProjection {
  String getInstanceName();

  PgPoolResourceState getState();

  long getResourceCount();
}
