/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import java.time.Instant;

/**
 * Usage statistics time bucket (audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.4 — when
 * {@code granularity} is set each group is subdivided into buckets; empty buckets are omitted and
 * never appear).
 *
 * <p>The six metrics share the semantics of {@link AuditStatsGroup}, counted only over events
 * falling within this bucket.
 *
 * @param bucketStart bucket start instant (UTC hour/day boundary, ISO-8601)
 * @param acquireCount successful acquire count within this bucket
 * @param acquireFailureCount failed acquire count within this bucket
 * @param releaseCount release/reclaim count within this bucket
 * @param avgLifetimeMs average slot lifetime in milliseconds within this bucket
 * @param maxLifetimeMs maximum slot lifetime in milliseconds within this bucket
 * @param totalLifetimeMs total slot lifetime in milliseconds within this bucket
 * @author kailash-sdk
 * @since 1.0
 */
public record AuditStatsBucket(
    Instant bucketStart,
    long acquireCount,
    long acquireFailureCount,
    long releaseCount,
    long avgLifetimeMs,
    long maxLifetimeMs,
    long totalLifetimeMs) {}
