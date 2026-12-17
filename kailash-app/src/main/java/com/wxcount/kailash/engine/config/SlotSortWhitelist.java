/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.Set;

public final class SlotSortWhitelist {

  public static final Set<String> SLOT_SORT_FIELDS =
      Set.of(
          "slotId",
          "category",
          "resourceName",
          "status",
          "ownerUsername",
          "callerApp",
          "callerRun",
          "expiresAt",
          "createdAt");

  public static final Set<String> SNAPSHOT_SORT_FIELDS =
      Set.of("snapshotId", "slotId", "createdAt");

  public static final Set<String> SLOT_STATS_SAMPLE_SORT_FIELDS =
      Set.of("sampledAt", "slotId", "category", "owner", "id");

  public static final Set<String> SLOT_STATS_HOURLY_SORT_FIELDS =
      Set.of("hourBucket", "owner", "category", "id");

  private SlotSortWhitelist() {

  }

  public static String validateSort(String field, Set<String> whitelist) {

    if (field == null || !whitelist.contains(field)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "sort field must be one of " + whitelist + ", got: " + field);
    }
    return field;
  }
}
