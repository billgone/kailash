/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * Usage statistics response (audit design
 * kailash/docs/superpowers/specs/2026-09-02-kailash-acquire-release-audit-design.md §5.4) — echoes
 * the query conditions + the grouped aggregate results.
 *
 * <p>The echo components correspond to the query scatter parameters of {@code AuditApi.auditStats}
 * (group dimension / period / granularity — carried by the engine-side service parameter object,
 * not an sdk type).
 *
 * @param groupBy the actual group dimension (echoes the stats query's groupBy)
 * @param from the actual interval lower bound (echo; {@code null} for whole-period)
 * @param to the actual interval upper bound (echo; {@code null} for whole-period)
 * @param granularity the actual time bucket granularity (echo; {@code null} for a whole-period
 *     aggregate)
 * @param groups the list of grouped aggregate results
 * @author kailash-sdk
 * @since 1.0
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuditStatsResult(
    String groupBy,
    Instant from,
    Instant to,
    Granularity granularity,
    List<AuditStatsGroup> groups) {}
