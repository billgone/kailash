/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Slot driver SPI (the plugin extension point). Each infra (ES/PG/...) implements one.
 *
 * <p>The slot business methods live on the parent interface {@link SlotOperations}; this interface
 * keeps the category static metadata methods plus the two {@code restoreCrossNamespace} overloads
 * (used only inside the acquireWithSnapshot composition path, never called cross-process on their
 * own).
 *
 * <p><b>engine↔driver contract (2026-10-11 privileged execution consolidation design §2.2 — closed
 * set of types)</b>: consumer specs are no longer passed through to drivers verbatim — the engine
 * splits them into two parameter types, so "consumer content" and "admin credentials" can never
 * both appear in the parameters of any method:
 *
 * <ul>
 *   <li>{@link ShellRequest} = admin credentials (with {@link InstanceHandle}) — phase-one shell
 *       preparation (the admin steps of shell building/teardown/snapshot/restore); consumer content
 *       cannot be smuggled in (the {@code ShellSpec} fields are fixed, with no SQL/JSON carrying
 *       fields)
 *   <li>{@link SeedRequest} + {@link SeedPayload} = slot credentials + consumer content — phase-two
 *       consumer input execution (provision seed loading/index creation, the slot steps of
 *       restore); content executes over a connection using the slot credentials. Since 2026-10-16
 *       m6 this request additionally carries the engine-filled instance handle — used only by
 *       drivers to locate the instance for trusted on-behalf installation of cluster-global objects
 *       (es index templates, with the installed content validated to lock the namespace to this
 *       group); the handle is never leaked to consumers
 * </ul>
 *
 * <p>Naming symmetry rule: the connection identity of each of the six lifecycle methods is knowable
 * from the parameter type alone — trying to obtain consumer content and execute it with admin
 * credentials under the new contract is a compile error in both directions.
 *
 * <p><b>Call-order contract of the two restore method pairs (2026-10-22 snapshot fidelity design
 * §2)</b>: restore is split into the same (rollback within the same namespace) and cross
 * (distribution across namespaces) pairs, each with an admin step + slot step overload. The engine
 * always calls them in a fixed order — <b>rollback</b> (the restore endpoint) always runs the two
 * steps "first {@code restoreSameNamespace(ShellRequest, ref)} then {@code
 * restoreSameNamespace(SeedRequest, ref)}"; <b>distribution</b> (acquire with snapshotId) is
 * composed by {@link SlotDrivers#acquireWithSnapshotComposition} and always runs the two steps
 * "first {@code restoreCrossNamespace(ShellRequest, ref)} then {@code
 * restoreCrossNamespace(SeedRequest, ref)}". No single-step restore path exists, and
 * implementations must not assume only one of the pair is called.
 *
 * <p><b>Default-method evolution principle (2026-10-22 SPI full-abstraction decision)</b>:
 * historically this interface carried empty defaults of the "each driver overrides only one" kind —
 * silent no-ops made "this method is not implemented" invisible at compile time; since 2026-10-22
 * all methods are abstract, and "no such step" is declared explicitly by the implementer as an
 * empty method body with a comment (compiler enforced + readable at a glance). Future SPI additions
 * follow the same rule: a default body is allowed only for "capability declaration (absence =
 * explicit failure/no behavior)" or a genuinely reusable common implementation; <b>silent-success
 * empty no-ops are forbidden</b>. The one exception in force is {@link
 * #performsInlineSeedProvision()} — a capability declaration (agent-only C2 Task 2): the default
 * {@code false} is the contract that every in-process driver, the embedded kernel shell, and the
 * remote agent dispatcher run under — the engine persists the acquired real
 * resourceName/credentials/connection onto the ALLOCATING row first, then issues a separate
 * provision. Only a driver whose own {@code acquire} seeds inline (none in the first-party set)
 * overrides it to {@code true}. A second capability declaration lives here since 2026-11-18 ({@link
 * #supportsAgent}, redis-pinned/ns delivery decision 41); the third, {@link
 * SlotOperations#reconcile} (redis-pinned/ns delivery decisions 32/33), sits on {@link
 * SlotOperations} since the 2026-11-24 merge — it is a business operation executed on the owning
 * agent (agent-only topology: the engine image has no drivers), so it must travel the
 * dispatcher→kernel→driver chain with a compile-pinned signature instead of staying on this
 * interface. A fourth default, {@link #validateInstanceDeclaration(InstanceHandle)}, adds only the
 * universal non-null instance check by default. A fifth default, {@link #capabilities()}, declares
 * optional resource-pool support; absence means the driver declares no pool capability. All these
 * defaults keep absence explicit rather than silently hiding an unsupported operation, consistent
 * with this principle. The 2026-12-23 PG extension-preinstall migration (kailash repo docs/55 (PG
 * acquire serial-region shrink design) §10.1) added {@link #prepareInstance(InstanceHandle)} as an
 * abstract method for the same reason — startup instance preparation either exists explicitly per
 * driver or not at all, never as an inherited no-op.
 *
 * <p>An implementation-level concept that exists only inside the Kailash server process; clients
 * never touch it directly, analogous to a JDBC Driver. The SPI is defined in the contract layer
 * (kailash-sdk) and implemented by plugin jars. Instance resolution belongs to the engine — drivers
 * no longer inject {@code InstanceCatalog}; {@link ShellRequest#instance()} carries the instance
 * handle already resolved by the engine.
 *
 * <p>Implementations belong to the service layer; {@code @Transactional} is forbidden (the
 * transaction boundary is in the facade).
 */
public interface SlotDriver extends SlotOperations {

  /** The category this driver handles (e.g. "elasticsearch"). */
  String categoryId();

  /**
   * List of supported resource version patterns. An empty list = the category has no version
   * concept ({@code spec.version} must be null).
   *
   * <p>Matching semantics: exact match, or {@code N.*} prefix match — {@code "8.*"} matches {@code
   * "8.4"}, but not a bare {@code "8"}.
   */
  List<String> supportedVersions();

  /**
   * Whether this category depends on instances registered in the instance pool.
   *
   * <p>true = acquire requires a healthy registered instance of {@code (category, version)} as a
   * precondition; false = an instanceless category (no instance concept; the engine skips placement
   * and binding, e.g. demo — its instance-mode toggle can make this override configurable).
   */
  boolean requiresInstances();

  /**
   * Used by the registration validation chain: whether instances of this category must carry admin
   * credentials (redis instances without a password override this to false).
   */
  boolean requiresAdminCredentials();

  /**
   * Validates an instance declaration before agent startup or the first registration, using only
   * constraints the driver can decide locally.
   *
   * <p>A violated constraint throws {@link com.wxcount.common.exception.BadRequestException} so the
   * invalid declaration fails agent startup instead of entering the engine-rejection / WebSocket-
   * disconnect / reconnect loop. The engine registration chain remains a second validation layer;
   * this method neither replaces it nor performs network probing.
   *
   * <p>The default implementation only verifies that the instance is non-null; it adds no
   * category-specific declaration constraints. Only MinIO overrides it today, reusing {@link
   * com.wxcount.kailash.sdk.spi.EndpointShapeValidator} for the bare HTTP(S) endpoint rule ({@code
   * http(s)://host:port}: lowercase scheme, explicit port 1..65535, no user info, no
   * path/query/fragment beyond a single trailing slash).
   *
   * @param instance the non-null instance declaration loaded by the agent
   * @throws NullPointerException if the instance is null
   * @throws com.wxcount.common.exception.BadRequestException if a locally decidable declaration
   *     constraint is violated
   */
  default void validateInstanceDeclaration(InstanceHandle instance) {
    Objects.requireNonNull(instance, "instance must not be null");
  }

  /**
   * Declares the optional resource-pool capabilities supported by this driver. The default empty
   * set means no resource-pool support.
   *
   * <p>This capability list differs from {@link #performsInlineSeedProvision()}: the latter only
   * defines whether seed runs inside acquire, not whether resource pooling is supported.
   *
   * @return immutable capability set; empty by default
   */
  default Set<DriverCapability> capabilities() {
    return Set.of();
  }

  /**
   * Startup instance preparation (2026-12-23 PG extension-preinstall migration — design doc kailash
   * repo docs/55 (PG acquire serial-region shrink design) §10.1): one-time work an instance needs
   * before it carries any slot (PG = verify the configured extension list against the instance and
   * install the missing ones).
   *
   * <p>Called by the agent startup orchestration — the standalone agent ({@code
   * AgentConnectionRunner#run}) and the embedded host ({@code
   * EmbeddedAgentHost#onApplicationReady}) — for every declared instance, after local declaration
   * validation and before login/connect/ registration. Any failure must throw: the host aborts
   * startup, so an unprepared instance is never registered as healthy (the engine marks instances
   * healthy upon registration, and acquire-time installation would turn a misconfigured list into a
   * 500 on every acquire). No concurrency: the startup orchestration is single-threaded and runs
   * before registration.
   *
   * <p>Implementations must be idempotent (every agent start re-runs this) and may use the admin
   * credentials carried by the handle. Categories without startup preparation declare that with an
   * explicit empty body and a comment (SPI full-abstraction rule — no silent defaults).
   *
   * @param instance handle of the instance to prepare (endpoint + admin credentials)
   * @throws com.wxcount.common.exception.BadRequestException a locally decidable configuration
   *     problem (e.g. the instance does not provide a configured extension)
   * @throws com.wxcount.common.exception.InternalErrorException the instance is unreachable or a
   *     preparation step failed against it
   */
  void prepareInstance(InstanceHandle instance);

  /**
   * Whether this category's driver supports slot delivery/reconciliation through instances declared
   * by an <b>arbitrary (BYOC customer-side) agent</b>
   * (kailash/docs/superpowers/specs/2026-10-15-kailash-byoc-agent-design.md; redis-pinned/ns
   * delivery decision 41; "spec §" below = workspace
   * docs/superpowers/specs/2026-11-11-redis-pinned-ns-design.md).
   *
   * <p>Topology history: in the split control/data-plane topology the dedicated AGENT registration
   * entry rejected, with 400 (no row written, no health set), any category for which this method
   * returns {@code false}. Since the agent-only topology (2026-11-21) the single registration
   * channel is {@code agent.register} (full replacement), and the same-stack agent legitimately
   * declares instances of routing categories (it carries the accompanying Camellia management
   * plane) — so the engine-side registration check is no longer applied (enforcing it would reject
   * the stack agent's own redis-pinned/ns declarations and brick the feature). The declaration
   * remains the category capability contract: delivery of a {@code false} category only works
   * through an agent that carries the same-stack management plane, and a bare instance declared
   * without that plane fails fast at acquire when the driver finds its management-plane attributes
   * missing.
   *
   * <p>default = {@code true} is a capability-declaration default (see the interface javadoc
   * "default-method evolution principle"): "not overridden" means "supported" — existing drivers
   * need zero changes, and both compilation and agent behavior stay as before; only categories that
   * explicitly do not support it override to {@code false}. redis-pinned / redis-ns override to
   * false: the slot delivery and reconciliation of routing categories depend on the same-stack
   * Camellia management plane (routes are manipulated via the management API, spec §10.1), while a
   * bare redis instance declared by a BYOC agent has no accompanying management plane, so the
   * driver has nothing to deliver through — BYOC for these two categories is a Non-Goal (spec §15).
   */
  default boolean supportsAgent() {
    return true;
  }

  /**
   * Upper bound of the single-instance capacity for this category — the {@code capacity} declared
   * at instance registration must satisfy {@code 1 ≤ capacity ≤ this value}.
   *
   * <p>Capacity is an <b>instance-level</b> concept: each instance declares its own capacity at
   * registration, and the engine counts placement against each instance's declared value ({@code
   * COUNT < capacity}). Instances of different sizes declare different values (e.g. pg-1 declares
   * 50, pg-2 declares 20), so mixed placement is naturally supported. This method provides the
   * ceiling for the declared value — since 2026-09-30 the seven plugins make it
   * Properties-configurable (default = the previously hardcoded value; overridable via env {@code
   * KAILASH_PLUGIN_<CAT>_MAX_CAPACITY}); only redis remains a protocol-fixed number (16 databases).
   */
  int maxCapacity();

  /**
   * Pure function with zero state: the engine passes the list of the instance's existing
   * resourceNames within a transaction, and the method returns the selected free resource slot.
   *
   * <p>An empty return {@link OptionalInt} = a non-slotted resource (resourceName is derived
   * randomly via spec.resourceName(slotId)); slotted resources (redis dbIndex/exclusive slots)
   * return the matched slot.
   */
  OptionalInt pickResourceSlot(Collection<String> existingResourceNames);

  /**
   * Capability declaration (agent-only C2 Task 2, the one sanctioned default — see the interface
   * javadoc's default-method evolution principle): whether this driver implementation performs the
   * acquire-path inline seed provision by itself when the engine calls {@link
   * #acquire(ShellRequest)} with a spec whose seed content is non-empty.
   *
   * <p>Default {@code false} — the universal first-party contract (in-process drivers, the embedded
   * kernel shell, and the remote agent dispatcher all run under it): the engine follows the bare
   * acquire with an explicit {@link #provision(SeedRequest, SeedPayload)} call ("bare acquire +
   * follow-up provision") — it persists the acquired real resourceName/credentials/connection onto
   * the ALLOCATING row first, then issues the provision, so a crash during provision still leaves a
   * row the sweeper can clean by the real resource name. Override to {@code true} only if this
   * implementation's own {@code acquire} seeds inline: the engine then skips its follow-up for that
   * acquire (guard against double seed loading).
   *
   * @return true = the implementation seeds inline within acquire; the engine must not issue a
   *     separate provision call for that acquire
   */
  default boolean performsInlineSeedProvision() {
    return false;
  }

  /**
   * Instance-level health probe (used by the registration validation chain and by the health
   * assembly of the instances list) — returns the probe result (up/down + detail). Protocol-level
   * probes (e.g. pg/es {@code SELECT 1} / the cluster health API) are implemented per driver; pure
   * port-level instances use {@link com.wxcount.kailash.sdk.slot.InstanceTcpProbe#probe} as the
   * fallback form.
   *
   * @param instance handle of the instance to probe (the endpoint comes from {@link
   *     InstanceHandle#endpoint()})
   * @return probe result (up/down + detail)
   */
  InstanceHealth probeInstanceHealth(InstanceHandle instance);

  /**
   * Cross-namespace distribution — <b>admin step</b>: loads the snapshot content into a <b>newly
   * created empty resource</b> (the acquire-with-snapshot composition path — snapshot as template,
   * distributed into a new slot). Division of labor with {@link #restoreSameNamespace(ShellRequest,
   * String)}: same is "clear and refill one's own" (the resource already exists, tables/structure
   * in place), cross is "build structure from scratch + load data" (the target resource is an empty
   * shell; the structure must be rebuilt from the snapshot payload).
   *
   * <p>Drivers that do not support template distribution (e.g. hatchet/chrome) throw {@link
   * UnsupportedOperationException} — the engine orchestration layer catches it and translates it
   * into an explicit 501 error ({@code kailash.snapshot.template_distribution_unsupported}), not a
   * 500 fallback.
   *
   * @param req shell request (materialized after the acquire shell-building write-back —
   *     resourceName is the new slot's final value)
   * @param snapshotRef snapshot reference (same as {@link #restoreSameNamespace(ShellRequest,
   *     String)})
   * @throws UnsupportedOperationException the category does not support template distribution
   *     (translated by the engine into 501)
   */
  void restoreCrossNamespace(ShellRequest req, String snapshotRef);

  /**
   * Cross-namespace distribution — <b>slot step</b>: the portion of the distribution restore
   * executed with slot credentials (same division of labor as {@link
   * #restoreCrossNamespace(ShellRequest, String)}). The engine composition always calls the admin
   * step first, then this method (call-order contract in the interface javadoc).
   *
   * @param req seed request (slot credentials + resourceName locates the resource)
   * @param snapshotRef snapshot reference
   * @throws UnsupportedOperationException the category does not support template distribution
   *     (translated by the engine into 501)
   */
  void restoreCrossNamespace(SeedRequest req, String snapshotRef);
}
