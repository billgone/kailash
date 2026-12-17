/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

/**
 * Snapshot creation request (the optional request body of {@code POST
 * /api/slots/{slotId}/snapshot}).
 *
 * <p>2026-10-20 design D1'
 * (kailash/docs/superpowers/specs/2026-10-20-kailash-snapshot-auto-delete-on-release-design.md):
 * baseline snapshots die with the slot by default — release cascades the delete with zero client
 * awareness, and crashes are covered by the slot TTL sweeper as a fallback; template snapshots pass
 * {@code false} explicitly (D1 semantics opt-in — kept on release, reclaimed by an explicit DELETE,
 * with quota as the fallback).
 *
 * @param autoDeleteOnRelease whether to cascade-delete this snapshot on release; {@code null} (not
 *     passed) is treated as {@code true}
 * @author kailash-sdk
 * @since 1.0
 */
public record SnapshotCreateRequest(Boolean autoDeleteOnRelease) {

  /** Default instance (unspecified = cascade delete on). */
  public static final SnapshotCreateRequest DEFAULT = new SnapshotCreateRequest(null);

  /**
   * Resolves the effective value ({@code null} → true — cascade delete by default).
   *
   * @return the effective flag
   */
  public boolean effectiveAutoDeleteOnRelease() {
    return autoDeleteOnRelease == null || autoDeleteOnRelease;
  }
}
