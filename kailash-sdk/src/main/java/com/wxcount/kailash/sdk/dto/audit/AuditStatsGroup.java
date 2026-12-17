/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Usage statistics per-group aggregate (audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.4 — each
 * group carries a fixed six metrics + optional time buckets).
 *
 * <p>{@code releaseCount} includes sweeper reclamation (leakage = {@code acquireCount -
 * releaseCount} is visible at a glance); the three lifetime metrics count only RELEASE/SUCCESS
 * rows.
 *
 * @param key group key (the {@code groupBy} dimension value, e.g. {@code redis} / {@code
 *     tangka-it})
 * @param acquireCount successful acquire count (ACQUIRE/SUCCESS)
 * @param acquireFailureCount failed acquire count (ACQUIRE/FAILURE)
 * @param releaseCount release/reclaim count (RELEASE, including the sweeper)
 * @param avgLifetimeMs average slot lifetime in milliseconds
 * @param maxLifetimeMs maximum slot lifetime in milliseconds
 * @param totalLifetimeMs total slot lifetime in milliseconds
 * @param buckets time bucket list (returned when {@code granularity} is set, empty buckets omitted;
 *     {@code null} = whole-period aggregate)
 * @author kailash-sdk
 * @since 1.0
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuditStatsGroup(
    String key,
    long acquireCount,
    long acquireFailureCount,
    long releaseCount,
    long avgLifetimeMs,
    long maxLifetimeMs,
    long totalLifetimeMs,
    List<AuditStatsBucket> buckets) {}
