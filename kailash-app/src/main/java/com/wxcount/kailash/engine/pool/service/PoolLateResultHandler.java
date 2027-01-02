/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.pool.service;

public interface PoolLateResultHandler {

  void onLatePrepareResult(String resourceId, long attempt, boolean succeeded, String resultJson);
}
