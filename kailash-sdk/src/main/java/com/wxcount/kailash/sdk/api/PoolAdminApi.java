/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.PgPoolInstanceView;
import java.util.List;

/** PostgreSQL empty-pool administration API; callers must have the ROOT role. */
public interface PoolAdminApi {

  /**
   * Lists capacity, pool capacity, state counts, oldest wait age, and redacted errors per instance.
   */
  List<PgPoolInstanceView> listPgPoolResources();

  /**
   * Marks an unrecoverable pool resource as DISCARDING; returns 404 when the resource is absent.
   */
  void discardPgPoolResource(String id);
}
