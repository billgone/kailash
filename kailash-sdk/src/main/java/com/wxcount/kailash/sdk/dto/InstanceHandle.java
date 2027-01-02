/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;

/**
 * full driver-view handle of a registered instance (admin credentials + attributes) — <b>exists
 * only inside data-plane processes (the kailash control plane or an agent)</b>; handed to drivers
 * via {@code InstanceCatalog} and never enters any outbound payload.
 *
 * <p>{@code healthy}/{@code activeSlots} are not part of this handle — drivers have no use for
 * runtime state in probing/operations; health and counting live in the engine cache; when a
 * sanitized description is needed, assemble it via {@link #toDescriptor(boolean, long, int)}.
 *
 * @param name instance name (unique within the category)
 * @param category resource category
 * @param version instance version (null = not declared)
 * @param endpoint access endpoint
 * @param managementUrl management-plane address (non-null only for dual-endpoint resources)
 * @param adminCredentials instance admin credentials (declared at registration)
 * @param attributes registration extras (free-form key-values for the driver; may be null —
 *     normalized to an empty map by the constructor, {@link #attributes()} is never null)
 * @author kailash-sdk
 * @since 1.0
 */
public record InstanceHandle(
    String name,
    String category,
    String version,
    String endpoint,
    String managementUrl,
    SlotCredentials adminCredentials,
    Map<String, String> attributes) {

  /**
   * attributes key for the base of the assembled chrome slot endpoint (the single agreed string of
   * the BYOC design spec §8.2 — shared by {@code LocalAgentInstanceCatalog} for assembly-time
   * injection and {@code ChromeSlotDriver} for two-tier resolution reads, zero magic strings on
   * either side).
   */
  public static final String PUBLIC_BASE_URL_ATTRIBUTE = "public_base_url";

  /**
   * Consumer connection address (PG = PgBouncer JDBC URL); management operations keep using
   * endpoint.
   */
  public static final String POOL_ENDPOINT_ATTRIBUTE = "poolEndpoint";

  /** JSON object declaring the instance pool (capacity/warmup). */
  public static final String POOL_ATTRIBUTE = "pool";

  /** Declared instance capacity; validated against the driver upper bound at agent startup. */
  public static final String CAPACITY_ATTRIBUTE = "capacity";

  /** Process-level empty-pool switch for the agent, injected by the local directory. */
  public static final String POOL_ENABLED_ATTRIBUTE = "poolEnabled";

  public InstanceHandle {
    attributes = attributes == null ? Map.of() : attributes;
  }

  /**
   * sanitized assembly: strips admin credentials and attributes and adds the health/count runtime
   * state to produce a consumer-safe description.
   *
   * <p>{@code agentId}/{@code tenantId}/{@code site} and the three probe/gauge fields ({@code
   * lastProbedAt}/{@code lastProbeDetail}/{@code gauges}) are always {@code null} — this handle is
   * the driver view inside a data-plane process and carries no ownership or probe-time info
   * (agent/tenant/site and the probe results live in the control-plane {@code ka_instance} row; the
   * engine takes the in-row values when assembling the egress).
   *
   * @param healthy health status (value at probe time)
   * @param activeSlots active slot count
   * @param capacity hard per-instance capacity cap (driver-declared, engine-validated range)
   * @return the sanitized description going into the instances list / {@code Slot.instance}
   */
  public InstanceDescriptor toDescriptor(boolean healthy, long activeSlots, int capacity) {
    return new InstanceDescriptor(
        name,
        category,
        version,
        endpoint,
        managementUrl,
        healthy,
        activeSlots,
        capacity,
        null,
        null,
        null);
  }
}
