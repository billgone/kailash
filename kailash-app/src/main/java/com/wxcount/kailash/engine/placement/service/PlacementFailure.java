/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.placement.service;

public enum PlacementFailure {

  SITES_EXHAUSTED_FALLBACK_DISABLED,

  ALL_AT_CAPACITY,

  NO_HEALTHY,

  GROUP_BOUND_UNAVAILABLE,

  PROVIDER_QUOTA_EXHAUSTED
}
