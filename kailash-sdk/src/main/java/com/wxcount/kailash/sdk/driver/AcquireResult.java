/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.ResourceConnection;
import com.wxcount.kailash.sdk.dto.SlotCredentials;

/**
 * Acquire write-back result (a one-way return value from driver → engine, introduced when the
 * immutable Slot record replaced SlotEntity: drivers no longer mutate their input; instead they
 * explicitly return the fields they have the final say over).
 *
 * <p>Ownership split: the driver owns credentials, the final resourceName, and the structured
 * connection — the connection is written back by the driver per this record (slot-connection
 * redesign design 2026-11-24 §4: every driver constructs the full {@link ResourceConnection}
 * subclass of its category, reading {@code instance.endpoint()}/{@code instance.managementUrl()} as
 * before; the engine never parses instance addresses nor knows any category's connection rules).
 * The slot's remaining fields (status etc.) are owned by the engine. If the driver throws, the
 * engine writes back no fields; the entity may still carry the resourceName placeholder supplied by
 * its category. Whether that name can be used for cleanup depends on the driver's placeholder
 * semantics: PG's acquire placeholder is only used for a deprovision no-op.
 *
 * <p>Connection write-back is nullable in this type: the target contract is that every driver
 * supplies it, and the two-argument constructor (connection = {@code null}) remains the
 * fixture/testing shape (the harness in-memory driver) and the not-yet-migrated interim form — a
 * production driver passing {@code null} defers connection knowledge it is now required to own.
 *
 * <p>The pub/sub channel prefix that redis-family drivers used to write back here is gone from the
 * write-back surface: it now lives on the redis connection subclasses ({@code channelPrefix} field,
 * Task 3 of the redesign), so it reaches consumers through {@code connection}/{@code urls} like
 * every other category-specific fact.
 *
 * @param credentials access credentials (nullable — e.g. a redis instance without a password
 *     returns null, and the consumer reads null as "no authentication needed"; same semantics as
 *     the old setCredentials(null))
 * @param resourceName final resource name (non-null; when the driver does not rename, the input
 *     {@code slot.resourceName()} is returned as-is — i.e. the engine's placeholder name takes
 *     effect; it differs only when redis writes back the dbIndex, redis-pinned writes back the
 *     dbIndex (chosen by the engine placement layer before being passed in, usually returned
 *     as-is), redis-ns writes back the slotId itself, or hatchet writes back the tenant UUID — for
 *     the redis-family three-category distinction see {@link
 *     com.wxcount.kailash.sdk.dto.Slot#resourceName})
 * @param connection the structured slot connection (the category's {@code @JsonTypeName}-annotated
 *     {@link ResourceConnection} subclass; nullable — see the class javadoc for the null semantics)
 * @param poolResourceId stable pool resource identity; {@code null} for ordinary non-pooled acquire
 * @param poolGeneration pool resource generation addressed by the acquire
 * @param poolAttempt pool resource attempt addressed by the acquire
 * @author kailash-sdk
 * @since 1.0
 */
public record AcquireResult(
    SlotCredentials credentials,
    String resourceName,
    ResourceConnection connection,
    String poolResourceId,
    Long poolGeneration,
    Long poolAttempt) {

  /**
   * Compatibility constructor without pool identity; the canonical constructor has six arguments.
   */
  public AcquireResult(
      SlotCredentials credentials, String resourceName, ResourceConnection connection) {
    this(credentials, resourceName, connection, null, null, null);
  }

  /** Returns a copy carrying the pool resource identity; the original result is unchanged. */
  public AcquireResult withPoolIdentity(String resourceId, Long generation, Long attempt) {
    return new AcquireResult(
        credentials, resourceName, connection, resourceId, generation, attempt);
  }

  /**
   * Two-argument constructor (connection = {@code null}) — the fixture/interim shape (see the class
   * javadoc): production drivers construct their full category connection and use the canonical
   * six-argument form.
   *
   * @param credentials access credentials
   * @param resourceName final resource name
   */
  public AcquireResult(SlotCredentials credentials, String resourceName) {
    this(credentials, resourceName, null, null, null, null);
  }
}
