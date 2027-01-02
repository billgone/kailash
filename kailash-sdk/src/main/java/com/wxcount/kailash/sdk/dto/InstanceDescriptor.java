/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Map;

/**
 * sanitized description of a registered instance (safe for consumers — no credentials); appears in
 * the {@code GET /api/categories/{cat}/instances} list and in {@link Slot#instance()}.
 *
 * <p>Value timing of the two fields {@code healthy}/{@code activeSlots}: the instances list
 * endpoint assembles them <b>live</b> at request time (probe + count); {@link Slot#instance()} is
 * assembled on the fly at the engine egress, where the two fields are fixed placeholders (healthy
 * always true, activeSlots always 0 — see the {@code instance} component note on {@link Slot}), and
 * the five registration fields take the registration info at assembly time.
 *
 * <p>The same placeholder semantics apply to the three probe/gauge fields {@code
 * lastProbedAt}/{@code lastProbeDetail}/{@code gauges}: only the instances list endpoint fills them
 * (from the live {@code ka_instance} row); the slot egress and the data-plane driver view always
 * carry {@code null} there — the egress and the handle hold no probe-time data.
 *
 * @param name instance name (unique at registration time, unique within the category)
 * @param category resource category
 * @param version instance version (declared at registration; null = not declared)
 * @param endpoint access endpoint (per-category form: PG JDBC URL / ES http URL / redis URL etc.)
 * @param managementUrl management-plane address (non-null only for dual-endpoint resources such as
 *     hatchet)
 * @param healthy health status (TCP/protocol probe; live value on the list endpoint, fixed
 *     placeholder true at the slot egress — see the class javadoc)
 * @param activeSlots number of leased slots on this instance: slots without a pool resource plus
 *     non-READY PostgreSQL pool resources (live value on the list endpoint, fixed placeholder 0 at
 *     the slot egress — see the class javadoc)
 * @param capacity hard per-instance capacity cap (declared by the agent-side inventory; the engine
 *     validates {@code capacity ≥ 1} — the driver.maxCapacity() ceiling check retired with the
 *     agent-only topology)
 * @param agentId username of the owning agent account of the instance (common key for instance
 *     ownership / command isolation / heartbeat; read-only — instance rows are agent-owned since
 *     the agent-only topology, V016)
 * @param tenantId tenant owning the instance (read-only; instances follow the registering agent
 *     account, PROVIDER/platform agents are {@code null}; multitenant and placement design
 *     kailash/docs/superpowers/specs/2026-10-17-kailash-multitenant-placement-design.md §3/§4)
 * @param site the site the instance resides in (read-only; inherited from the registering agent's
 *     site tag, one half of the isolation key {@code (tenantId, site)}; {@code null} for
 *     PROVIDER/platform-agent instances)
 * @param lastProbedAt time of the most recent instance probe (reported by the agent heartbeat and
 *     persisted in the {@code ka_instance} row; filled only on the instances list endpoint — see
 *     the class javadoc)
 * @param lastProbeDetail probe detail text (success context, or the DOWN reason on failure; same
 *     list-endpoint-only timing as {@code lastProbedAt})
 * @param gauges instance-level resource-watermark readings from the latest probe (PG =
 *     connections/connections_limit; key meanings declared by {@code SpecModule#gaugeFields()});
 *     {@code null} = the category collects no gauges; same list-endpoint-only timing as {@code
 *     lastProbedAt}
 * @author kailash-sdk
 * @since 1.0
 */
public record InstanceDescriptor(
    @JsonProperty("name") String name,
    @JsonProperty("category") String category,
    @JsonProperty("version") String version,
    @JsonProperty("endpoint") String endpoint,
    @JsonProperty("managementUrl") String managementUrl,
    @JsonProperty("healthy") boolean healthy,
    @JsonProperty("activeSlots") long activeSlots,
    @JsonProperty("capacity") int capacity,
    @JsonProperty("agentId") String agentId,
    @JsonProperty("tenantId") String tenantId,
    @JsonProperty("site") String site,
    @JsonProperty("lastProbedAt") Instant lastProbedAt,
    @JsonProperty("lastProbeDetail") String lastProbeDetail,
    @JsonProperty("gauges") Map<String, Long> gauges) {

  /**
   * eleven-parameter convenience construction — the three probe/gauge fields default to null. Used
   * by the slot egress ({@code Slot#instance()}) and the data-plane driver view ({@link
   * InstanceHandle#toDescriptor}), which carry no probe-time data; only the instances list endpoint
   * fills them from the live {@code ka_instance} row.
   */

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public InstanceDescriptor(
      String name,
      String category,
      String version,
      String endpoint,
      String managementUrl,
      boolean healthy,
      long activeSlots,
      int capacity,
      String agentId,
      String tenantId,
      String site) {
    this(
        name,
        category,
        version,
        endpoint,
        managementUrl,
        healthy,
        activeSlots,
        capacity,
        agentId,
        tenantId,
        site,
        null,
        null,
        null);
  }

  /**
   * nine-parameter convenience construction (the tenant/site ownership fields and the three
   * probe/gauge fields default to null) — compatibility entry for existing call forms (plugin test
   * fixtures / wire round-trip tests); the slot egress and the data-plane driver view ({@link
   * InstanceHandle#toDescriptor}) use the eleven-parameter form above — the handle carries no
   * tenant/site or probe-time info.
   *
   * @param name instance name
   * @param category resource category
   * @param version instance version
   * @param endpoint access endpoint
   * @param managementUrl management-plane address
   * @param healthy health status
   * @param activeSlots leased-slot count: slots without a pool resource plus non-READY PostgreSQL
   *     pool resources
   * @param capacity capacity cap
   * @param agentId owning agent account of the instance
   */

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public InstanceDescriptor(
      String name,
      String category,
      String version,
      String endpoint,
      String managementUrl,
      boolean healthy,
      long activeSlots,
      int capacity,
      String agentId) {
    this(
        name,
        category,
        version,
        endpoint,
        managementUrl,
        healthy,
        activeSlots,
        capacity,
        agentId,
        null,
        null);
  }
}
