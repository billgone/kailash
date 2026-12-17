/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto;

import java.util.Map;
import java.util.Set;

/**
 * instance probe result (return value of {@code SlotDriver#probeInstanceHealth}).
 *
 * <p>{@code detail} carries the probe context (e.g. {@code "tcp host:port reachable"} / failure
 * reason), used for registration validation and for surfacing health info in the instances list; it
 * carries no credentials.
 *
 * <p><b>discoveredContexts (chrome CDP Task 10
 * (kailash/docs/superpowers/plans/2026-09-05-kailash-chrome-cdp.md), reverse reconciliation of
 * orphan contexts)</b>: the set of isolation-domain identifiers discovered incidentally during
 * probing — after /json/version liveness, the chrome driver fills in the set of existing
 * browserContextIds via {@code Target.getBrowserContexts}, and the engine health scheduler compares
 * it against the slot ledger (outside the ledger = orphan context; alert only, no automatic
 * dispose, kailash/docs/superpowers/specs/2026-09-05-kailash-chrome-cdp-design.md §4.3). Factories
 * of the other categories default to an empty set (reconciliation naturally skips — the component
 * is a category-neutral Optional data plane, not a chrome-specific contract).
 *
 * @param up whether healthy (reachable)
 * @param detail probe details (success/failure reason; non-empty semantics, filled in by the
 *     implementor)
 * @param discoveredContexts set of isolation-domain identifiers discovered by the probe (chrome =
 *     browserContextId); null is normalized to an empty set, defensively copied by the compact
 *     constructor
 * @param gauges instance-level resource-watermark readings taken at probe time (PG =
 *     connections/connections_limit; key meanings declared per category by {@code
 *     SpecModule#gaugeFields()}); {@code null} = this category collects no gauges — semantically
 *     distinct from an empty map; non-null values are defensively copied by the compact constructor
 * @author kailash-sdk
 * @since 1.0
 */
public record InstanceHealth(
    boolean up, String detail, Set<String> discoveredContexts, Map<String, Long> gauges) {

  public InstanceHealth {
    discoveredContexts = discoveredContexts == null ? Set.of() : Set.copyOf(discoveredContexts);

    if (gauges != null) {
      gauges = Map.copyOf(gauges);
    }
  }

  /**
   * Healthy factory (no isolation-domain discovery — zero-change compatibility surface for the
   * existing 7 drivers; no gauges).
   */
  public static InstanceHealth up(String detail) {
    return new InstanceHealth(true, detail, Set.of(), null);
  }

  /**
   * Healthy factory (carries isolation-domain discovery — the data source for chrome
   * reconciliation; no gauges).
   */
  public static InstanceHealth up(String detail, Set<String> discoveredContexts) {
    return new InstanceHealth(true, detail, discoveredContexts, null);
  }

  /**
   * Unhealthy factory (down has no discovery surface — a probe that never reached liveness has no
   * isolation domains to enumerate, and no gauges either).
   */
  public static InstanceHealth down(String detail) {
    return new InstanceHealth(false, detail, Set.of(), null);
  }

  /**
   * Healthy factory carrying resource-watermark gauges (PG = connections/connections_limit). The
   * key meanings are declared per category by {@code SpecModule#gaugeFields()} so consumers can
   * render the readings without knowing the driver.
   */
  public static InstanceHealth up(String detail, Map<String, Long> gauges) {
    return new InstanceHealth(true, detail, Set.of(), gauges);
  }
}
