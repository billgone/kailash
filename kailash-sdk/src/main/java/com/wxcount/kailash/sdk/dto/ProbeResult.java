/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * probe results (three kinds of read-only observation: health/logs/stats).
 *
 * <p>All three probes are read-only and do not change slot state; they hang under {@code ProbeApi}.
 * Return values are expressed as nested records so callers get strongly typed results per probe
 * kind (instead of bare Maps).
 *
 * @author kailash-sdk
 * @since 1.0
 */

@SuppressWarnings("PMD.MissingStaticMethodInNonInstantiatableClass")
public final class ProbeResult {

  private ProbeResult() {}

  /**
   * slot health probe result.
   *
   * @param slotId unique slot identifier
   * @param status current slot status
   * @param healthDetail resource-side native health indicator (free text, display-only, never
   *     parsed — ES cluster color / PG health color / redis·hatchet UP·DOWN); division of labor
   *     with {@code status} (the verdict enum)
   * @param probedAt probe time (UTC)
   */
  public record HealthProbe(
      String slotId, SlotStatus status, String healthDetail, Instant probedAt) {}

  /**
   * slot log probe result (paging + search).
   *
   * @param slotId unique slot identifier
   * @param page current page number (0-based)
   * @param size entries per page
   * @param total total number of hits
   * @param entries log entries (each with timestamp/level/message)
   */
  public record LogsProbe(
      String slotId, int page, int size, long total, List<Map<String, Object>> entries) {}

  /**
   * slot data statistics result.
   *
   * @param slotId unique slot identifier
   * @param docCount total document count
   * @param sizeBytes space used (human-readable, e.g. "1.2gb")
   * @param extra additional info (mapping summary etc.)
   */
  public record StatsProbe(
      String slotId, long docCount, String sizeBytes, Map<String, Object> extra) {}
}
