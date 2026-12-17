/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

/**
 * Slot usage hourly pre-aggregated group row ({@code GET /api/slot-stats/hourly} response row; slot
 * usage data design kailash/docs/superpowers/specs/2026-11-23-kailash-slot-usage-data-design.md
 * §3.5/§5) — a client projection of a {@code ka_slot_stats_hourly} row, the data source for trend
 * charts and usage reports.
 *
 * <p><b>Group-level row</b>: the aggregation key is (hourBucket, owner, tenantId, agentId,
 * category) — the multiple slots of the same group in the same hour are compressed into {@code
 * slotCount} and the metric columns, <b>no slotId dimension</b> (sorting/filtering does not include
 * it either). Hourly rows are never cleaned up (retention = forever), keeping the full history for
 * yearly trends.
 *
 * @param hourBucket UTC top of the aggregated hour (that hour's sample window [hour, hour+1h) is
 *     compressed into this row)
 * @param owner slot holder userId (group key component); {@code null} = platform-level/unowned
 * @param tenantId owning tenant (group key component); {@code null} = platform-level
 * @param agentId executing agent account username (group key component); {@code null} =
 *     instanceless and similar shapes
 * @param category slot category (group key component); nullable (legacy rows)
 * @param slotCount distinct slot count in this group (includes slots whose probes all failed —
 *     holding is a fact independent of probe success)
 * @param sampleCount raw sample row count in this group (includes probe-failure sentinel rows —
 *     failure is also an observed fact)
 * @param docCountLastSum Σ(each slot's <b>last valid</b> sample docCount within the hour) — "the
 *     user's total data volume across slots at the end of the hour", the primary usage-trend metric
 *     (last instead of average per slot: multiple samples within an hour are not counted
 *     repeatedly; if the last is -1 fall back to the last non-(-1) sample of that hour; slots all
 *     -1 are not counted). <b>{@code null} = the group has no valid sample at all (all probes
 *     failed) — that is "unknown", not empty data; never treat it as 0</b>; the presentation layer
 *     shows "—"
 * @param docCountMax the maximum over all <b>valid</b> samples (docCount ≥ 0) in this group
 *     (single-slot peak diagnostic metric, not last-only). <b>{@code null} = the group has no valid
 *     sample (not 0)</b>; presentation layer shows "—"
 * @author kailash-sdk
 * @since 1.0
 */
public record SlotStatsHourly(
    Instant hourBucket,
    String owner,
    String tenantId,
    String agentId,
    String category,
    Long slotCount,
    Long sampleCount,
    Long docCountLastSum,
    Long docCountMax) {}
