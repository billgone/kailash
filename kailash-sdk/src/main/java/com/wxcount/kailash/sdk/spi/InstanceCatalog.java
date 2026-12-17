/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.spi;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import java.util.List;
import java.util.Optional;

/**
 * Instance catalog of registered instances (implemented by engine, consumed by drivers) — looks up
 * the full handle of a registered instance by {@code (category, name)}.
 *
 * <p>Defined in the sdk contract layer to keep the dependency direction: plugin drivers depend only
 * on the sdk, and engine's implementation is injected into drivers via construction/wiring
 * (sdk←engine/driver; drivers never depend back on engine).
 *
 * <p>Implementation semantics
 * (kailash/docs/superpowers/specs/2026-09-01-kailash-instance-pool-design.md §5.3): when disposing
 * an existing slot hits a missing instance mapping (registration deleted / never migrated) → {@link
 * #require} throws {@link BadRequestException} and the caller marks the slot FAILED for manual
 * retry — never silently skipped.
 *
 * @author kailash-sdk
 * @since 1.0
 */
public interface InstanceCatalog {

  /**
   * Fetches a registered instance by name (including admin credentials).
   *
   * @param category the resource category
   * @param name the instance name
   * @return the full instance handle
   * @throws BadRequestException the instance is not registered (disposing an existing slot with a
   *     missing mapping is marked FAILED for retry,
   *     kailash/docs/superpowers/specs/2026-09-01-kailash-instance-pool-design.md §5.3)
   */
  InstanceHandle require(String category, String name);

  /**
   * Fetches a registered instance by name (non-throwing form).
   *
   * @param category the resource category
   * @param name the instance name
   * @return the full instance handle; not registered → empty
   */
  Optional<InstanceHandle> find(String category, String name);

  /**
   * Lists all registered instance handles of a category (added by instance pool 2026-09-03 Task 14,
   * kailash/docs/superpowers/plans/2026-09-01-kailash-instance-pool.md — the hatchet admin endpoint
   * resolves its management-plane connection from "the single registered instance" and needs
   * enumeration rather than name lookup). The iteration order is up to the implementation (engine
   * orders by instance name); callers must not rely on ordering.
   *
   * @param category the resource category
   * @return all instance handles of the category (empty list when no instances are registered)
   */
  List<InstanceHandle> list(String category);
}
