/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.time.Instant;

/**
 * slot snapshot (used to skip provision during restore).
 *
 * <p>snapshotId is globally unique; restore rebuilds the slot's provisioned state by snapshotId,
 * sparing the re-load of seed data.
 *
 * @param snapshotId snapshot unique identifier
 * @param slotId the associated slot
 * @param createdAt snapshot creation time (UTC)
 * @param autoDeleteOnRelease whether to cascade-delete this snapshot on release (2026-10-20 design
 *     D1': true = the baseline dies with the slot (default); false = the template-snapshot D1
 *     opt-in — kept on release, reclaimed by an explicit DELETE)
 * @param sizeBytes payload byte size frozen at creation time (a snapshot payload is a frozen copy,
 *     so this is the final value). {@code null} = the driver does not persist the payload into the
 *     snapshot store (or the size has not been backfilled) — renderers must treat {@code null} as
 *     "no data" and must NOT display it as {@code 0}
 * @param category the slot category the snapshot belongs to (redundantly frozen from the slot row
 *     at creation — cross-slot restore validation and list filtering need no join)
 * @param agentId the agent account username that executed the snapshot; {@code null} for snapshots
 *     of instanceless slots and for rows created before the agent_id column existed
 * @param tenantId the owning tenant frozen from the slot row at claim time; {@code null} for rows
 *     created before the tenant_id column existed (2026-11-23 slot usage data design, V023 — legacy
 *     rows are never backfilled)
 * @author kailash-sdk
 * @since 1.0
 */
public record Snapshot(
    String snapshotId,
    String slotId,
    Instant createdAt,
    boolean autoDeleteOnRelease,
    Long sizeBytes,
    String category,
    String agentId,
    String tenantId) {}
