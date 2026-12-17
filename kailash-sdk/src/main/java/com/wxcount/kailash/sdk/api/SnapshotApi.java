/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

/**
 * Snapshot resource contract (restore + delete).
 *
 * <p>Split by REST resource: snapshot is an independent resource ({@code POST
 * /snapshots/{snapshotId}/restore} + {@code DELETE /snapshots/{snapshotId}}), separate from the
 * slot write operations ({@link SlotApi}). Snapshot creation (taking a snapshot) still belongs to
 * {@link SlotApi#snapshot} (semantically a slot write operation: a snapshot is taken on a slot),
 * while restore/delete operate on an existing snapshot resource, hence the separate interface.
 *
 * <p><b>Three-party implementation contract</b>:
 *
 * <ul>
 *   <li><b>Server Facade</b>: Snapshot Facade implements {@code SnapshotApi} (in-process,
 *       transaction boundary + orchestration)
 *   <li><b>Server Controller</b>: Snapshot Controller implements {@code SnapshotApi} (REST entry
 *       point)
 *   <li><b>Generated Client</b>: OpenAPI generated (Java/Python/TS), calls the remote REST endpoint
 * </ul>
 *
 * <p><b>Design constraints</b>:
 *
 * <ul>
 *   <li>No Spring types, no entity dependencies — exposes DTOs only
 *   <li>Exceptions are propagated via {@code com.wxcount.common.exception.BaseException} subclasses
 * </ul>
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface SnapshotApi {

  /**
   * restore: restores slot data from a snapshot (skipping the seed loading of provision).
   *
   * @param snapshotId unique snapshot identifier
   */
  void restore(String snapshotId);

  /**
   * deleteSnapshot: deletes the snapshot row + payload files (owner or ROOT; 404 before 403 to
   * prevent enumeration).
   *
   * <p>Colliding with an in-flight restore/acquire-with-snapshot is an extremely narrow window —
   * the restoring side can simply fail fast on {@code snapshot not found} and retry; no reference
   * counting is added (design D1 of 2026-10-08).
   *
   * @param snapshotId unique snapshot identifier
   */
  void deleteSnapshot(String snapshotId);
}
