/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

/**
 * Optional resource-pool capabilities declared by a driver. Only the empty pool is implemented in
 * this release; the initialized pool is reserved for future use.
 *
 * <p>These capabilities differ from {@link SlotDriver#performsInlineSeedProvision()}: that method
 * describes whether acquire performs seed inline, not a resource-pool capability.
 */
public enum DriverCapability {
  EMPTY_POOL,
  INITIALIZED_POOL
}
