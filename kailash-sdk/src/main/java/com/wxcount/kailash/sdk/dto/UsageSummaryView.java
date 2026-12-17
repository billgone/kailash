/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import java.util.List;

/**
 * Per-user usage summary row ({@code GET /api/usage/summary}; slot usage data design
 * kailash/docs/superpowers/specs/2026-11-23-kailash-slot-usage-data-design.md §3.4) — one row per
 * user: slot counts and lifetime + snapshot count and byte total + latest-hour data volume.
 *
 * <p><b>The aggregation key is owner_user_id (the slot holder), not the operator</b>: RELEASE
 * events from sweeper reclamation have {@code operator=system}, ROOT-initiated deletes have {@code
 * operator=ROOT} — neither is the holder. Aggregating by holder keeps a user's TTL-reclaimed
 * releaseCount and slotLifetimeMs from falling out of that user's row. The six-metric semantics
 * match the per-group six metrics of {@code GET /api/audit/stats} (acquireCount=ACQUIRE/SUCCESS,
 * acquireFailureCount=ACQUIRE/FAILURE, releaseCount=all RELEASE; the three lifetime metrics only
 * rows with RELEASE/SUCCESS and non-null slotLifetimeMs).
 *
 * <p><b>Time window semantics (callers must read)</b>: the query parameters {@code from}/{@code to}
 * <b>only apply to the six metrics</b> (a closed-interval window over audit event occurredAt);
 * {@link #snapshotCount}/{@link #snapshotBytesTotal} are <b>current stock</b> (unaffected by the
 * window), and {@link #latestHour} takes the newest non-empty rollup row (also unaffected) — three
 * different windows, stated explicitly so callers do not assume one shared window.
 *
 * @param ownerUserId holder userId (stable key — username can change, userId cannot; the
 *     aggregation key)
 * @param username display name (resolved via the user directory); {@code null} = deleted user or
 *     directory temporarily unreachable (the row is not dropped — historical usage still appears
 *     under ownerUserId)
 * @param acquireCount successful acquire count (audit events ACQUIRE/SUCCESS, within the window)
 * @param acquireFailureCount failed acquire count (ACQUIRE/FAILURE, within the window)
 * @param releaseCount release/reclamation count (all RELEASE outcomes, including sweeper
 *     reclamation; within the window)
 * @param avgLifetimeMs average slot lifetime in ms (rows with RELEASE/SUCCESS and non-null
 *     slotLifetimeMs; no sample = 0)
 * @param maxLifetimeMs maximum slot lifetime in ms (same criteria; no sample = 0)
 * @param totalLifetimeMs cumulative slot lifetime in ms (same criteria; no sample = 0)
 * @param snapshotCount current snapshot stock row count ({@code ka_snapshot} owner = this user,
 *     <b>not limited by the from/to window</b>; rows with NULL sizeBytes are <b>counted</b> in this
 *     number — snapshots whose driver wrote no store entry are still a holding)
 * @param snapshotBytesTotal current snapshot byte total (<b>not limited by the from/to window</b>;
 *     rows with NULL sizeBytes are <b>excluded</b> from the total — a missing byte metric does not
 *     masquerade as 0. Always non-null: no snapshots/all NULL = 0, the established SQL
 *     SUM-ignores-NULL + coalesce semantics, the same query as the per-owner byte quota recheck
 *     {@code SnapshotRepository#sumSizeByOwner})
 * @param latestHour this user's newest non-empty hourly rollup row (the {@code
 *     ka_slot_stats_hourly} group with the max hourBucket for this owner, the data source for trend
 *     charts and "current data volume"; <b>not limited by the from/to window</b>). {@code null} =
 *     the user has no rollup rows yet
 * @author kailash-sdk
 * @since 1.0
 */
public record UsageSummaryView(
    String ownerUserId,
    String username,
    long acquireCount,
    long acquireFailureCount,
    long releaseCount,
    long avgLifetimeMs,
    long maxLifetimeMs,
    long totalLifetimeMs,
    long snapshotCount,
    Long snapshotBytesTotal,
    LatestHour latestHour) {

  /**
   * Latest-hour data volume view (the {@code ka_slot_stats_hourly} group with the max hourBucket).
   *
   * @param hourBucket UTC top of the newest rollup hour
   * @param categories per-category data volume of that hour (ascending by category name; multiple
   *     agent rows of the same hour+category are summed first — same criteria as the web trend
   *     chart's (hourBucket, category) secondary aggregation)
   * @author kailash-sdk
   * @since 1.0
   */
  public record LatestHour(Instant hourBucket, List<CategoryDataVolume> categories) {}

  /**
   * Latest-hour data volume of a single category.
   *
   * @param category slot category (e.g. {@code redis})
   * @param docCountLastSum sum of the last valid sample docCount of that hour; {@code null} = every
   *     rollup row of this category in that hour had no valid value (probe failed — "unknown",
   *     never masquerading as 0; the presentation layer maps null → "—", consistent with the rollup
   *     null contract)
   * @author kailash-sdk
   * @since 1.0
   */
  public record CategoryDataVolume(String category, Long docCountLastSum) {}
}
