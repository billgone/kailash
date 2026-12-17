/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

public record AgentPlacementMeta(String pool, double weight) {

  public static final String POOL_PROVIDER = "PROVIDER";
}
