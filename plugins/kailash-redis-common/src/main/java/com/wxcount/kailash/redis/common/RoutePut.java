/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.redis.common;

public record RoutePut(
    String backendUrl,
    int db,
    String slotUser,
    String slotPassword,
    String helperUser,
    String helperPassword) {

  private static final String MASKED = "***";

  @Override
  public String toString() {
    return "RoutePut[backendUrl="
        + backendUrl
        + ", db="
        + db
        + ", slotUser="
        + slotUser
        + ", slotPassword="
        + MASKED
        + ", helperUser="
        + helperUser
        + ", helperPassword="
        + MASKED
        + "]";
  }
}
