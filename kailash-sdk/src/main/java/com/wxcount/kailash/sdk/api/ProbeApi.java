/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.ProbeResult;

/**
 * Read-only slot observation contract (probes hang off slots and never change state).
 *
 * <p><b>Three-party implementation contract</b>:
 *
 * <ul>
 *   <li><b>Server Facade</b>: Slot Facade implements {@code ProbeApi} (in-process, read-only
 *       transactions)
 *   <li><b>Server Controller</b>: Slot Controller implements {@code ProbeApi} (REST entry point)
 *   <li><b>Generated Client</b>: OpenAPI generated (Java/Python/TS), calls the remote REST endpoint
 * </ul>
 *
 * <p><b>Design constraints</b>:
 *
 * <ul>
 *   <li>No Spring types, no entity dependencies — exposes DTOs only
 *   <li>All three probes are read-only and never trigger slot state changes
 *   <li>Exceptions are propagated via {@code com.wxcount.common.exception.BaseException} subclasses
 * </ul>
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface ProbeApi {

  /**
   * Slot health probe.
   *
   * @param slotId unique slot identifier
   * @return health probe result (status / healthDetail / probedAt)
   */
  ProbeResult.HealthProbe health(String slotId);

  /**
   * Slot log retrieval (paginated + keyword search).
   *
   * @param slotId unique slot identifier
   * @param page page number (0-based)
   * @param size entries per page
   * @param query keyword (may be null)
   * @return log probe result (pagination info + entries)
   */
  ProbeResult.LogsProbe logs(String slotId, int page, int size, String query);

  /**
   * Slot data statistics.
   *
   * @param slotId unique slot identifier
   * @return stats probe result (docCount / sizeBytes / extra)
   */
  ProbeResult.StatsProbe stats(String slotId);
}
