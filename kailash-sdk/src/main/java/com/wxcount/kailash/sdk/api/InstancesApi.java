/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import java.util.List;

/**
 * Instance registration read contract
 * (kailash/docs/superpowers/specs/2026-09-01-kailash-instance-pool-design.md §4.2; the
 * registration/deregistration REST entry points were retired with the agent-only topology design §2
 * decision 12 — the only registration channel is the declarative agent.yml via {@code
 * agent.register}, design doc
 * kailash/docs/superpowers/specs/2026-11-21-kailash-agent-only-topology-design.md) — list external
 * instances.
 *
 * <p><b>Three-party implementation contract</b> (same as {@link CategoriesApi}):
 *
 * <ul>
 *   <li><b>Server Facade</b>: Instance Facade implements {@code InstancesApi} (in-process
 *       orchestration)
 *   <li><b>Server Controller</b>: Instance Controller implements {@code InstancesApi} (REST entry
 *       point)
 *   <li><b>Generated Client</b>: OpenAPI generated (Java/Python/TS), calls the remote REST endpoint
 * </ul>
 *
 * <p><b>Design constraints</b>: no Spring types, no entity dependencies — exposes DTOs only;
 * exceptions are propagated via {@code com.wxcount.common.exception.BaseException} subclasses.
 * Credential redaction: the returned {@link InstanceDescriptor} never contains instance admin
 * credentials (they live only in the owning agent's local configuration — agent-only topology
 * design §1).
 *
 * <p><b>Authorization</b>
 * (kailash/docs/superpowers/specs/2026-09-01-kailash-instance-pool-design.md §4.2 authorization
 * matrix): list is allowed read-only for USER (tenant-filtered) — the check lives in this
 * contract's in-process implementation (the facade), and the controller only performs protocol
 * adaptation.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface InstancesApi {

  /**
   * Lists all registered instances of a category (redacted) — each item assembles healthy (the
   * current value maintained by the owning agent's heartbeat reports) + activeSlots (a live count)
   * in real time.
   *
   * @param category resource category
   * @return redacted descriptor list sorted by instance name (a valid category with no instances
   *     returns an empty list)
   * @throws com.wxcount.common.exception.NotFoundException unknown category (CATEGORY_NOT_FOUND)
   */
  List<InstanceDescriptor> listInstances(String category);
}
