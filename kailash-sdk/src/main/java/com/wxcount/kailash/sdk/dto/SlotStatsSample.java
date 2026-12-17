/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;
import tools.jackson.databind.JsonNode;

/**
 * Slot data-volume raw sample row ({@code GET /api/slot-stats/samples} response row; slot usage
 * data design kailash/docs/superpowers/specs/2026-11-23-kailash-slot-usage-data-design.md §3.3/§5)
 * — a client projection of a {@code ka_slot_stats_sample} row.
 *
 * <p>The attribution columns (owner/tenantId/agentId/category) are <b>frozen</b> from the slot row
 * at sample write time — after the slot is physically deleted on release, sample history can still
 * be attributed via them and queries need no join (design §3.3, same idea as audit event
 * attribution).
 *
 * @param slotId ID of the slot the sample belongs to (historical rows still attribute/filter by it
 *     after the slot is gone)
 * @param category slot category; nullable (legacy rows)
 * @param owner slot holder userId; {@code null} = platform-level/unowned slot (visible to ROOT
 *     only)
 * @param tenantId owning tenant (frozen at write time); {@code null} = platform-level
 * @param agentId executing agent account username (resolved via the slot's bound instance at write
 *     time and frozen); {@code null} = instanceless / the bound instance row disappeared
 * @param sampledAt sample time (UTC, stamped at row write)
 * @param docCount document count inside the slot. <b>Sentinel semantics</b>: {@code -1} = driver
 *     probe failed (not data) — the presentation layer treats it as "unknown", <b>never as 0 /
 *     never in numeric aggregation</b>; {@code null} = column empty. Rollup aggregation excludes
 *     sentinels (design §3.5)
 * @param sizeBytes data volume (a category-specific string: minio is a byte amount, mysql is a
 *     row-count string, rabbitmq is a message-count string — not a unified number, not part of
 *     numeric aggregation). <b>Sentinel semantics</b>: {@code "unknown"} = probe failed/unknowable
 *     (not data) — the presentation layer treats it as "unknown", <b>never as empty string/0</b>
 * @param extra category-specific extra info returned by the driver probe (structured JSON object —
 *     open key set, each category's field set is decided by its driver, aligned with the {@code
 *     AuditEventView.detail} JsonNode convention); {@code null} when the driver attached none
 * @author kailash-sdk
 * @since 1.0
 */
public record SlotStatsSample(
    String slotId,
    String category,
    String owner,
    String tenantId,
    String agentId,
    Instant sampledAt,
    Long docCount,
    String sizeBytes,
    JsonNode extra) {}
